# eblocker-lists workflow

The list package is built from `subprojects/eblocker-lists`
(`mvn -o -B -Pupdate-lists -DskipTests clean package` online with a local
Maven `settings.xml`/`EBLOCKER_MAVEN_SETTINGS` if not cached) with:

* `JAVA_TOOL_OPTIONS=-Djdk.tls.maxCertificateChainLength=30` (UT Capitole
  chain length >10),
* `-Djava.net.preferIPv4Stack=true`,
* `-DhttpCachePath=/var/cache/eblocker-lists-build` (download cache).

`tools/apt-server/refresh-eblocker-lists.sh` (run from the monorepo root)
runs the build against `subprojects/eblocker-lists`, normalises the jdeb
filename (`.daily+...` → `~daily+...`) to match the Debian `Version`, drops
the previous `eblocker-lists` package from `/var/lib/eblocker-vm/debs`,
regenerates `SHA256SUMS` and publishes the signed repository via
`tools/apt-server/publish.sh`. `tools/apt-server/install-lists-cron.sh`
installs the daily 01:30 cron job.

Included public lists: EasyList, EasyList Germany, EasyPrivacy, EasyList
Cookie, DuckDuckGo Tracker Radar, uBlock Origin filters, eBlocker CSV rules,
parental-control domain filters (misc, gambling, gaming, music, porn, social
media, video, piracy, fragFINN, ads, trackers, top-level bloom filters) with
15 metadata entries, malware URLs + IPv4/IPv6 port lists, intermediate CAs,
scriptlets, app modules and search-engine metadata. Proprietary providers
(Proteus/MalwarePatrol, BPjM, URLhaus) need API keys and are skipped
(`includeProprietaryLists=false`); BPjM is an empty optional list.

Verified on VM 106 and the rebuilt VM image (see `docs/VM_IMAGE.md`,
`docs/APT_SERVER.md`, `evidence/proxmox-vm-106/`): ads/trackers HTTP/HTTPS
pattern blocking, Plug&Play DNS blocking, parental-control DNS blocking,
video filter present (3,621 domains, ID 7), automatic `eblocker-lists`
upgrade in an automatic update window, and >20 MB filter-cache reload after
the eblocker-crypto 2.9.8 fix.
