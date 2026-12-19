# ADR-0011: Replace Cling with jUPnP 4 and MapDB 1 with MapDB 3

* **Status:** Accepted — implemented in modernization branch
* **Date:** 2026-12-18
* **Related:** `eblocker-parent/pom.xml`, `eblocker-icapserver/pom.xml`, `org.eblocker.server.upnp`, `org.eblocker.server.common.data.statistic`

## Context

Two backend libraries were unmaintained: Cling 2.1.2 for UPnP IGD port
forwarding (router discovery/add/delete mappings for eBlocker Mobile) and
MapDB 1.0.9 for blocked-domain statistics. Both are small-footprint usages
that can be migrated without changing user-facing APIs.

## Decision

1. Replace Cling with **jUPnP 4.0.0** (`org.jupnp`, `org.jupnp.support`,
   `org.jupnp.transport.jetty12`). jUPnP 3.x embeds a Jetty 9 transport
   incompatible with the project's Jetty 12.1.16; 4.0.0 ships a dedicated
   Jetty 12 transport. The UPnP package/imports and tests are migrated;
   `UpnpService.startup()` is now called explicitly (jUPnP no longer starts
   in the constructor), and the log4j logger name is updated.
2. Replace MapDB 1.0.9 with **MapDB 3.1.0** in the blocked-domain statistics
   service/loader: `DBMaker.fileDB(...).transactionEnable().closeOnJvmShutdown()`,
   `db.treeMap(...).createOrOpen()`, serializer API and null-DB guards.
   MapDB 1 and 3 file formats are incompatible; on open failure
   (legacy/corrupt files) the loader removes old `.db`/`.p`/`.t` and MapDB 3
   `.wal.*` files and recreates a fresh empty DB (one-time statistics reset,
   documented in code). MapDB 3 cannot delete named maps, so resets/orphan
   cleanup clear maps and empty maps are ignored on reload.

## Consequences

* No Cling or MapDB 1.0.9 jars remain; both libraries are maintained and
  Java 21 compatible. Existing UPnP behavior and API are preserved.
* Blocked-domain statistics reset once on first startup after upgrade.
* jUPnP sends its own initial M-SEARCH in addition to eBlocker's search
  (harmless duplicate packet); no explicit shutdown hook was added (matches
  previous behavior).

## Verification / open items

* Focused UPnP/statistics tests (36) green; full backend suite 2172 tests,
  0 failures, 6 skipped; full package build green.
* On-device: real router IGD discovery and port-mapping add/delete/list over
  WANIPConnection/WANPPPConnection; watchdog/timeout behavior; confirm
  statistics DB recreation with legacy file.
