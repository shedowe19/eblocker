# ADR-0002: Guice dependency injection with ordered subsystem lifecycle

* **Status:** Accepted
* **Date:** 2026-12-18
* **Related:** `eblocker-icapserver/src/main/java/org/eblocker/server/app/EblockerServerApp.java`, `common/EblockerModule.java`, `common/startup/SubSystemServiceIndex.java`, `common/data/systemstatus/SubSystem.java`

## Context

The ICAP server has many singletons with strict startup dependencies:
config loading, Guice bindings, Redis connection, schema migrations, event
listeners, background schedulers, ICAP server, network state machine,
optional USB restore, HTTPS/SSL service, services, and REST controllers. The
HTTP boot server must be available before Redis/HTTPS so that startup errors
can be shown to the user.

The existing code uses Google Guice (`EblockerModule` extending
`ConfigurableModule`), constructor injection, `@Named` configuration
bindings from `configuration.properties` (+ local overlay), assisted
injection factories, and annotation-driven subsystem ordering
(`@SubSystemService`, `@SubSystemInit`, `@SubSystemShutdown`).

## Decision

1. Keep **Guice** as the dependency-injection container for the backend
   (single injector per process; no Spring migration in this phase).
2. Service lifecycle stays annotation-driven:
   * `@SubSystemService(SubSystem.X, initPriority=...)` marks a singleton as
     part of a subsystem; services must be bound in `EblockerModule` so
     `SubSystemServiceIndex` can discover them.
   * `@SubSystemInit` methods run in subsystem order and priority order;
     `@SubSystemShutdown` methods are registered as shutdown hooks.
   * `SubSystemUsageInterceptor` enforces subsystem ordering for bound
     service calls.
3. Keep the **two-phase startup** (`bootPhase` for Guice + HTTP boot server;
   `runtimePhase` for Redis, ICAP, HTTPS, services, REST) and its startup
   status reporting.
4. Configuration is bound via `Names.bindProperties`; the packaged
   `configuration.properties` is overlaid at startup by
   `localConfiguration.path` (`/opt/eblocker-icap/conf/configuration.properties`).

## Consequences

* Startup ordering is explicit and testable; `SubSystemServiceIndex` rejects
  services that are not explicitly bound.
* Constructor injection keeps dependencies visible and unit tests simple
  (JUnit 5 + Mockito are used).
* Guice is an older, low-activity dependency; upgrades must keep AOP
  interceptors and assisted injection working on Java 21.
* Misordered initialization is caught at startup by the subsystem usage
  interceptor rather than at first request.

## Alternatives considered

* **Spring Boot / Micronaut migration** — deferred: large rewrite with no
  functional benefit for the current phase.
* **Manual wiring / service locator** — rejected: would hide dependencies
  and complicate the existing constructor-injected test suite.

## Verification / open items

* Java 21 build and test suite pass with Guice 7.0.0 / jakarta.inject pinned in
  `eblocker-top`/`eblocker-parent`.
* New services must be added to `EblockerModule` and covered by subsystem
  ordering tests if they have startup dependencies.
