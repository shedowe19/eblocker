# ADR-0001: EUPL-1.2 for eBlocker and the Squid GPL boundary

* **Status:** Accepted
* **Date:** 2026-12-18
* **Related:** [`LICENSE.md`](../../LICENSE.md), `eblocker-squid` (separate repository), `eblocker-ui/package.json`

## Context

The eBlocker backend, UI, and supporting modules are distributed under the
European Union Public Licence v. 1.2 (EUPL-1.2); the root `LICENSE.md` contains
the licence text, and Java/script source files carry the EUPL-1.2 header.

The HTTP(S) proxy in the product is Squid, which is distributed under the
GNU General Public License (GPL, version 2 or later upstream). eBlocker uses
a patched Squid fork maintained in a separate repository
(`eblocker/eblocker-squid`; an older `eblocker/squid` fork also exists). Squid
is a separate process outside this repository. The backend communicates with
Squid over process boundaries and network protocols (ICAP on port 1344, the
Squid external ACL protocol on port 7777, generated configuration/ACL files,
and shared TLS certificate files).

Some metadata in the UI still declares `"license": "UNLICENSED"`
(`eblocker-ui/package.json`, `eblocker-ui/bower.json`), which conflicts with
the repository licence and needs cleanup in the UI migration or a follow-up
change.

## Decision

1. This repository (`eblocker`) remains licensed under **EUPL-1.2**.
2. Squid and the eBlocker Squid patches remain in a **separate GPL-licensed
   repository/process**. We do not copy Squid source into this repository
   and do not link GPL code into eBlocker Java binaries; interaction stays
   at arm's length via network protocols, generated config/ACL files, and
   helper scripts.
3. New source files in this repository include the EUPL-1.2 header used by
   surrounding files (see [CONTRIBUTING.md](../../CONTRIBUTING.md)). New
   third-party dependencies must have licences compatible with EUPL-1.2
   distribution and the appliance image.
4. The UI `license` metadata should be corrected to EUPL-1.2 when the UI
   packaging is modernized; until then it is tracked as a metadata defect,
   not a change to the repository licence.

## Consequences

* The Java backend and UI can be distributed under EUPL-1.2 without mixing
  GPL source into the same repository.
* Squid fixes must be contributed/backported to the Squid fork repository,
  not to `eblocker`.
* Distribution compliance for Squid (source availability, notices) is
  handled alongside the Squid package/image build.
* Any new dependency licence check remains part of code review.

## Alternatives considered

* **Move everything to GPL** — rejected: changes the existing licensing
  posture of the Java backend/UI and is outside this modernization's scope.
* **Merge Squid patches into the main repository** — rejected: increases
  licence-boundary risk and build coupling; Squid's Debian-derived build
  already lives separately.

## Verification / open items

* Verify the exact Squid licence text in the `eblocker-squid` repository
  when its packaging is next touched (upstream Squid is GPL-2.0-or-later;
  the fork's debian/copyright should be authoritative).
* Fix `UNLICENSED` metadata in UI files as part of UI migration hygiene.
* This ADR is documentation of the existing practice; it is not legal advice.
