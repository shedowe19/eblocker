# ADR-0009: Replace the RestExpress fork with Jetty 12 and an in-house HTTP layer

* **Status:** Accepted — implemented in modernization branch
* **Date:** 2026-12-18
* **Related:** ADR-0003 (rest ICAP/netty-icap decision remains), `eblocker-parent/pom.xml`, `eblocker-icapserver/pom.xml`, `org.eblocker.server.http.web`, `http/server/EblockerHttpsServer.java`

## Context

The HTTP(S) REST/static server on ports 3000/3443 previously used the
`org.eblocker:restexpress:0.12.2` fork. The fork is pinned in GitHub Packages,
had low release activity, and couples the application to its custom
`Request`/`Response`/preprocessor/JSON serialization API. Modernization
required Java 21 compatibility, maintained TLS support (dynamic HTTPS
enable/disable/SSLContext swap), and removing a stale fork from the
security-sensitive HTTP entry point while keeping all 365 route declarations
and controller/service behavior working.

## Decision

1. Replace RestExpress with embedded **Jetty 12.1.16** core
   (`jetty-server`, `jetty-http`, `jetty-io`, `jetty-util`) managed by a new
   in-house HTTP layer under `org.eblocker.server.http.web`:
   `Request`, `Response`, `Route`, `RouteBuilder`, `RouteMapping`,
   `RouteResolver`, `Action`, `Preprocessor`, `Postprocessor`, `WebServer`,
   exception types and `JsonHttpSerializer`.
2. Keep the existing controller interfaces and `(Request, Response)`
   signatures; `EblockerHttpsServer` registers the same routes with the same
   fluent `uri`/`regex`/`action`/`method`/`name`/`flag`/`noSerialization`
   API, so controller and service code only changed imports.
3. Preserve observable RestExpress behavior: path/query parameters merged
   into headers, case-insensitive headers, attachments, resolved routes and
   flags, preprocessor → action → postprocessor → finally processor order,
   reflection invocation with boot-phase proxy mapping to HTTP 503, JSON
   mapper configuration parity (field visibility, non-null, unknown-property
   tolerance, date formats, `IpAddressModule`, `JavaTimeModule`), raw
   `ByteBuf`/`String` responses for `noSerialization` routes, 404/405 + Allow,
   content negotiation, request size limit (413), and error message bodies
   used by the UI.
4. Keep **Netty** for the ICAP stack (`netty-icap`) and as the in-memory
   `ByteBuf` body type; Netty HTTP server code is no longer used.
5. Use Jetty connector management for HTTPS: HTTP is bound in `run()`;
   `updateSSLContext()` binds/swaps/stops only the HTTPS connector while HTTP
   stays available; `SSLContextHandler` listener and `portConnected` semantics
   are preserved.

## Consequences

* RestExpress and its repository dependency are gone from the build and
  `target/lib`; Jetty 12.1.16 is a maintained dependency from Maven Central.
* New HTTP-layer tests cover request/response/JSON parity, routing,
  error mapping, proxy 503, raw responses, request limits and dynamic TLS
  add/rebind/remove (embedded Jetty). Full backend suite: 2151 tests,
  0 failures, 6 skipped; full Maven reactor build and `.deb` packaging pass.
* Risks to verify on appliance hardware: real `SSLContextHandler` renewal/IP
  change/disable-enable flow; stopping the old HTTPS connector may close
  active HTTPS connections during swap (HTTP unaffected); Jetty's TLS
  defaults with the supplied SSLContext; thread-pool sizing differs slightly
  (Jetty floor of 16 threads); oversized requests now consistently return
  413 + `Connection: close`.
* `RestExpress` fork remains in the GitHub organization as historical code
  but is no longer consumed by `eblocker`.

## Alternatives considered

* **Keep the RestExpress fork** — rejected: low activity, Java 21/runtime
  risk, security-sensitive HTTP entry point tied to an unmaintained fork.
* **Javalin 7 / Undertow / Spring Boot** — viable, but Jetty core gave direct
  control over synchronous handlers, dynamic connector lifecycle and minimal
  dependencies with the least behavioral distance.
* **Rewrite all controllers onto a new framework API** — rejected for this
  phase: mechanical migration preserved 365 route declarations and existing
  controller tests.

## Verification / open items

* Done: `./mvnw -B -ntp -DskipTests clean package`; backend tests
  (`-DargLine='-Duser.language=en -Duser.country=US'`) 2151/0 failures;
  certificate-validator 65 tests; new `org.eblocker.server.http.web` tests.
* On-device: verify HTTPS renewal/disable/enable, browser flows for setup,
  advice, settings, dashboard and controlbar, static gzip/cache headers, and
  reverse-proxy/header behavior.
