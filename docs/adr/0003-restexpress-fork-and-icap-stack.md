# ADR-0003: RestExpress fork for HTTP(S) and netty-icap for ICAP

* **Status:** Superseded for the HTTP layer by ADR-0009 (RestExpress replaced by Jetty 12); netty-icap decision remains active.
* **Date:** 2026-12-18
* **Related:** `eblocker-parent/pom.xml`, `eblocker-icapserver/pom.xml`, `http/server/EblockerHttpsServer.java`, `icap/server/EblockerIcapServer.java`, ecosystem repos `eblocker/RestExpress` and `eblocker/netty-icap`

## Context

The backend exposes both a REST/static-file server (HTTP 3000, HTTPS 3443)
and an ICAP server (1344) accepted by Squid. The original project builds on
two eBlocker forks maintained in the organization:

* `org.eblocker:restexpress:0.12.2` (fork of RestExpress, a Netty-based
  microservice framework) for routing, preprocessors/postprocessors, and
  serialization.
* `org.eblocker:netty-icap:2.1.5` (fork of netty-icap) for ICAP protocol
  encoding/decoding on Netty.

Both are resolved through GitHub Packages
(`https://maven.pkg.github.com/eblocker/...`). The eBlocker-specific patches
in those forks are not documented in this repository.

## Decision

1. Keep the existing **RestExpress fork + Netty** stack for the HTTP(S)
   server and the **netty-icap fork** for the ICAP server during this
   modernization phase. The fork artifacts stay version-pinned in
   `eblocker-icapserver/pom.xml` (`version.restexpress=0.12.2`,
   `version.netty.icap=2.1.5`) and are consumed from GitHub Packages.
2. Keep the ICAP server on Netty directly (`EblockerIcapServer` binds
   `0.0.0.0:1344`) and the request/response processor chains in
   `TransactionProcessorsModule`.
3. Any needed fixes to RestExpress/netty-icap go through their upstream
   repositories and are consumed as new pinned versions; do not vendor their
   source here.
4. Build/CI must authenticate to GitHub Packages with a token that can read
   packages; no credentials are committed (see ADR-0007).

## Consequences

* The REST/ICAP pipeline, preprocessors, and ICAP transaction handlers remain
  unchanged while Java 21/runtime hardening proceeds.
* The project depends on forks with low release cadence; security and
  compatibility patches in those forks require separate maintenance.
* RestExpress's lifecycle is custom (`EblockerHttpsServer` implements its
  own preprocessors for boot gating, JWT/AppContext security, dashboard
  authorization, cache-control, and exception logging).
* If RestExpress becomes incompatible with Java 21 or unmaintained, a later
  ADR should evaluate replacing the HTTP layer (for example Undertow/Jetty
  or a supported framework) independently from the ICAP protocol layer.

## Alternatives considered

* **Replace RestExpress with Spring Boot/Undertow now** — deferred: too
  large for this phase and would mix security/runtime modernization with an
  HTTP framework rewrite.
* **Vendor the forks into this repo** — rejected: duplicates source and
  complicates license/version tracking.

## Verification / open items

* Confirm the exact patch sets in `eblocker/RestExpress` and
  `eblocker/netty-icap` (separate repos) and record them in their READMEs or
  this ADR later.
* Verify Java 21 runtime tests for the ICAP server and REST server on the
  modernization branch; watch for reflection/Netty issues in the forks.
