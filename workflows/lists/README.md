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
Annoyances (optimized), uBlock Origin Badware Risks and Privacy, HaGeZi Multi
PRO and Threat Intelligence Feeds mini (adblock format, eBlocker-ready; pattern
groups id 3 and id 7), eBlocker CSV rules, parental-control domain filters
(misc, gambling, gaming, music, porn, social media, video, piracy, fragFINN
search-helper whitelist, ads, trackers, top-level bloom filters, malware) with **14 metadata entries**,
malware URLs + IPv4/IPv6 port lists, intermediate CAs, scriptlets, app modules
and search-engine metadata.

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
review before commercial redistribution). The stale justdomains lists (static
since 2022-10-03), umbrella snapshots, the separate popupads-onlydomains DNS
list and Peter Lowe's list remain removed: HaGeZi Multi PRO covers pop-up ads
and large parts of the former ads/tracker domains. The icapserver wrapper
sizes the JVM heap dynamically from available RAM and list sizes for the full
HaGeZi Multi PRO and TIF mini adblock pattern lists. Malware URL feeds use the
public OpenPhish community feed, DigitalSide Threat-Intel latest URLs and
PhishTank. No API-key or paid list providers are configured anymore: the
proprietary BPjM, MalwarePatrol and URLhaus integrations were removed from the
active build and package.

Verified on fresh 4 GB VM overlays and VM 106 with the final package
(`4.1.2.20261220014119` / lists `3.1.0~daily+20261220014211`; evidence under
`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261220014119/`):
HaGeZi Multi PRO + TIF Mini pattern blocking, Plug&Play DNS blocking via
HaGeZi PRO onlydomains and Disconnect.me, parental/malware DNS lists,
malware URL/IP feeds active on first boot (M1 fix), no D1 overblocking,
APT via local CA and ZeroSSL, and memory stability with the dynamic
`-Xmx1920m` heap on 4 GB (0 OOM; 2 GB is insufficient for the full set).
