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
Cookie, DuckDuckGo Tracker Radar, uBlock Origin filters, AdGuard Base/German/
Annoyances (optimized), uBlock Origin Badware Risks and Privacy, Peter Lowe's
Ad and tracking server list, HaGeZi Fake (adblock format, eBlocker-ready),
eBlocker CSV rules, parental-control domain filters (misc, gambling, gaming,
music, porn, social media, video, piracy, fragFINN, ads, trackers, top-level
bloom filters, malware) with **14 metadata entries**, malware URLs +
IPv4/IPv6 port lists, intermediate CAs, scriptlets, app modules and
search-engine metadata.

Free public domain/DNS blocklists are combined with the existing sources:
HaGeZi DNS blocklists (Multi PRO `wildcard/pro-onlydomains.txt` in both the
ads and trackers lists; Multi PRO is an all-in-one list duplicated across both
DNS categories and deduplicated in the combined top-level ADS/TRACKERS bloom
filter; Threat Intelligence mini `wildcard/tif.mini-onlydomains.txt` in the
malware list; NSFW, Gambling mini, Anti-Piracy), Phishing Army extended, The
Block List Project (Phishing and Scam), Spam404 main blacklist and
Disconnect.me services.json (Advertising into the ads list; Analytics,
FingerprintingInvasive, FingerprintingGeneral, Cryptomining and Social into
the trackers list; the Disconnect list is published under CC BY-NC-SA 4.0,
review before commercial redistribution). The full HaGeZi Multi PRO and
Threat Intelligence mini adblock pattern lists (~361k rules) exceed the
eBlocker JVM heap limits (500m/981m) and are therefore not loaded as pattern
lists; Multi PRO and TIF mini are used as DNS-onlydomain lists only, and the
small eBlocker-ready HaGeZi Fake adblock list is used as a pattern list.
Peter Lowe's list therefore remains included; the stale justdomains lists
(static since 2022-10-03), umbrella snapshots and the separate
popupads-onlydomains DNS list remain removed: Multi PRO covers pop-up ads and
large parts of the former ads/tracker domains. Malware URL feeds use the
public OpenPhish community feed, DigitalSide Threat-Intel latest URLs and
PhishTank. No API-key or paid list providers are configured anymore: the
proprietary BPjM, MalwarePatrol and URLhaus integrations were removed from the
active build and package.

Verified on VM 106 and the rebuilt VM image before this list refresh (see
`docs/VM_IMAGE.md`, `docs/APT_SERVER.md`, `evidence/proxmox-vm-106/`):
ads/trackers HTTP/HTTPS pattern blocking, Plug&Play DNS blocking,
parental-control DNS blocking, video filter present (3,621 domains, ID 7),
automatic `eblocker-lists` upgrade in an automatic update window, and >20 MB
filter-cache reload after the eblocker-crypto 2.9.8 fix. The refreshed lists
are validated by the fresh package build and the `eblocker-lists` unit tests,
not on a VM during this change.
