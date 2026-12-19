# ADR-0006: Squid fork maintenance and patch cadence

* **Status:** Accepted (current practice documented); cadence is **to be confirmed by maintainers**
* **Date:** 2026-12-18
* **Related:** `eblocker/squid` and `eblocker/eblocker-squid` repositories, `docs/ECOSYSTEM.md`, `eblocker-icapserver/src/main/package/conf/squid.*`, `eblocker-docs/BuildPackages.md`

## Context

eBlocker does not use stock Squid unmodified: it ships a Squid fork with
eBlocker changes (Debian packaging integration, redirect/SSL error page
paths, ICAP/ACL behavior, certificate validator integration, Tor marking,
and configuration hooks). The organization contains two Squid
repositories: `eblocker/squid` (older fork, last pushed 2025-02) and
`eblocker/eblocker-squid` (described as Debian Squid sources imported from
the Debian Squid team repository with eBlocker modifications, last pushed
2025-10).

This repository only generates Squid configuration (`squid.static`,
`squid.ssl.template`, ACL files, `squid-eblocker.conf`) and interfaces with
Squid over ports 3128/3130/1344/7443/7777; it does not contain Squid source.

## Decision

1. Treat **`eblocker-squid`** as the maintained Squid fork for new work;
   `eblocker/squid` is legacy unless maintainers confirm otherwise. Updates
   are made in the Squid repository, not by patching binaries on appliances.
2. Track the Debian Squid package version as the rebase base. Upstream
   security updates to Squid/Debian must be evaluated promptly; rebase
   eBlocker patches onto the new Debian source and rebuild the
   `eblocker-squid` package.
3. Keep the **interface contract** with this repo explicit:
   * config templates/paths in `/opt/eblocker-icap/conf/squid.*` and
     generated `/opt/eblocker-icap/network/squid-eblocker.conf` (copied by
     `squid_reconfigure`);
   * ICAP services `127.0.0.1:1344/request` and `/response`;
   * certificate validator `127.0.0.1:7443`, cert generator
     `/var/lib/ssl_db`, CA key/cert from `/opt/eblocker-icap/keys/ssl/`;
   * external ACL helper `/opt/eblocker-icap/bin/squid-helper-connection`
     to `127.0.0.1:7777`;
   * external ACL files under `/etc/squid/` and
     `/opt/eblocker-icap/network/`;
   * error directory `/opt/eblocker-baseconfig/squid-errors`.
   Any change to these interfaces must update both repositories and the
   tests/config in this repo.
4. No automated upstream-tracking or CVE-watch process is verified in this
   checkout; maintainers should define a concrete cadence (e.g. monthly
   review plus emergency response for Squid security advisories).

## Consequences

* Squid patches remain isolated under the GPL boundary (ADR-0001).
* A Squid rebase can require synchronized updates to config templates,
  error pages, helper scripts, and certificate validator protocol.
* Two Squid repositories create drift/confusion; archiving or clearly
  marking `eblocker/squid` as legacy would reduce risk (proposal, not done).
* Without a defined cadence, appliance images can lag Debian Squid security
  fixes.

## Alternatives considered

* **Use unmodified Debian Squid** — not currently feasible: eBlocker relies
  on fork behavior/config integration (details to be documented in the
  Squid fork's own README).
* **Move to an external reverse proxy (e.g. mitmproxy) for filtering** —
  out of scope; would be a major architecture change.

## Verification / open items

* Confirm which Squid repository the current appliance image build uses
  (`eblocker-build` / package pipeline) and document the exact pinned
  Squid version there.
* Define and record the patch-review cadence and owner with maintainers.
* Verify `squid_reconfigure` copies generated config to the path expected by
  the packaged Squid unit.
