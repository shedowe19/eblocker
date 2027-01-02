# Test workflows

Scripts are kept next to the evidence they produced and copied here for
convenience:

* `ci/` — local tests for the CI helpers and package boot guards:
  `test_summarize_test_reports.py` (unit tests + XML fixtures for
  `workflows/ci/summarize-test-reports.py`), `test-release-assets.sh`
  (synthetic `.deb` dry-run test for `workflows/ci/verify-release-assets.sh`,
  including GitHub's `~` -> `.` release-asset filename normalization and the
  CoreDNS changelog version check), `test-coredns-version.sh` (bumps/defaults
  and optional built `.deb` metadata, systemd-unit, DNSSEC-config and md5sums
  checks), `test-squid-boot-race.sh`
  (installed Squid unit ordering/restart/wait-helper behavior, config port
  coupling and fresh-install start guard) and `test-quic-proxy-unit.sh`
  (QUIC proxy CA `ConditionPathExists` guard, CA path unit and packaging/build
  wiring).
* `rpi/` — `test-expand-root.sh` synthetic loop-image test for the first-boot
  root auto-expand mechanism in `tools/rpi/eblocker-expand-root` (needs root,
  loop devices, `qemu-aarch64` binfmt, the 4.6.2 RPi `.img.xz` and ~12 GiB
  free in `WORK`; temporarily stops/restarts `udisks2`; detailed steps and
  evidence in `docs/RASPBERRY_PI_IMAGE.md` and
  `/var/lib/eblocker-vm/evidence/rpi-auto-expand/`).
* `updater/` — `test-install-eblocker-updates.sh` static regression test for
  the non-interactive updater `dist-upgrade` conffile options, the
  `eblocker-icapserver`/`eblocker-ui` removal guard, download-before-wait
  ordering (`--download-only` before the wait, `--no-download` install after
  it), the manual/automatic update start scripts/marker, the
  `/etc/default/eblocker-updater` environment wiring, the backend-managed
  settings file parser/security and its packaging as a dpkg conffile
  (`pom.xml` jdeb data entry + directory exclusion + owned updater settings
  directory); `test-quiet-network.sh` deterministic (fake-clock) tests for the
  updater's quiet-network deferral decision path, env validation/bounds,
  `/proc/net/dev` parser, managed-settings overlay (precedence, invalid
  values, symlink/oversize rejection, no shell evaluation), download-before-
  wait ordering, install timing, download failure abort, plan change
  re-download/recheck, apt-lock absence during waits, (idle/burst/limit,
  thresholds, missing/late counters, rollover, list-only/empty plans, manual
  bypass/preemption, disabled opt-out, removal refusal, marker cleanup on all
  failure paths, overflow/leading-zero env fallback, parser fixtures and
  virtual-interface filtering) plus post-install staging/pending-reboot
  scenarios; `test-restart-bundling.sh` deterministic tests for maintainer
  script staging helpers (marker/env active, dedupe/sanitize, mode 0600,
  no direct reboot-required touch), controlled restart drain/order/timeout
  fail-safe, reboot-need classification and coalescing, gated reboot quiet
  wait/announcement/manual override/timeout/failure/flags, and recovery
  forced reboot with marker cleanup; `test-updater-logging.sh` asserts the
  updater unit uses `append:` log outputs (no `truncate:`), simulates
  systemd's `ExecStart`/`ExecStopPost` log-open semantics to prove logs survive
  service stop while `ExecStopPost` still removes the running marker (including
  a `truncate:` negative control mirroring the QA repro), and verifies startup
  truncation keeps logs bounded to one run; `test-dhcp-log-hardening.sh`
  covers the root-only `/var/log/eblocker-dhcp` writer hook/helper, baseconfig
  postinst legacy log and stock old `updateIP` conffile migration (including
  modified-conffile preservation), `log-read-safe` adversarial
  symlink/FIFO/hardlink/owner/race cases, diagnostics DHCP/system-log
  functional output plus root-safe output-dir/staging/publish regression
  probes (symlinked OUT_DIR/output file/subdir, malicious victim tree,
  extra/odd argv, no shell chown) and grep size caps; `test-packaged-helpers.sh` extracts the built
  eblocker-icapserver and eblocker-baseconfig debs and verifies packaged
  helpers/hooks/dirs are byte-identical to source (guards against Maven
  filtering corruption), contain no build-host paths, pass syntax checks and
  execute state-write, lock-creation, restart-helper and safe-log behavior.
  The source suites run in `.github/workflows/verify.yml` (`Test updater
  scripts`); the package verification step checks
  `/etc/default/eblocker-updater` in `conffiles`,
  `/opt/eblocker-icap/updater/` `0750 icapd:icapd`, helper modes 0755
  root:root, `/var/log/eblocker-dhcp` `0700 root:root`, the baseconfig helper/
  hook/tmpfiles, and runs `test-packaged-helpers.sh`.
* `proxmox-vm-106/` — Playwright/Chromium UI suites (`ui-nav2.mjs`,
  `ui-functional.mjs`, `ui-controlbar-pause.mjs`, `ui-update-install.mjs`,
  `ui-update-check-final.mjs`, `ui-lists-update.mjs`) and API backup checks
  (`api-backup.py`, `api-backup-verify.py`). They target
  `https://10.0.17.90:3443` / the Proxmox VM 106; `ui-nav.mjs` is the earlier
  route probe variant.
* `../evidence/*/scripts/` — lifecycle, backup v7/security, UI, update-flow,
  UPnP, local-license and final verification scripts from earlier work.
* `../tools/vm/visual-check.mjs` — visual matrix; run with
  `VISUAL_HTTP_BASE`/`VISUAL_HTTPS_BASE`/`VISUAL_OUT`/`VISUAL_CHROMIUM`.
* QGA/API helpers: `../workflows/proxmox/qga-exec.py`,
  `../tools/vm/eblocker-vm.sh`.

Key environment expectations: host chromium at `/usr/bin/chromium` (or
`VISUAL_CHROMIUM`), Playwright core from the `eblocker-ui/node_modules`
checkout, test device at `10.0.17.90` (or override `base` in the scripts).
Test scripts contain only synthetic test values (e.g. backup test password
`TestBackupPass-2026!`) and no production credentials.
