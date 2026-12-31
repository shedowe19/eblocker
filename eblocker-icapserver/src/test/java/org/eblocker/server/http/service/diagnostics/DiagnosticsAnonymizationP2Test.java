package org.eblocker.server.http.service.diagnostics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticsAnonymizationP2Test {
    private static final String SYSTEM_TOKEN = "EBMARK-SYSTEM-TOKEN-1234567890";
    private static final String CLIENT_IP = "192.0.2.250";
    private static final String GATEWAY = "10.77.88.1";
    private static final String DNS1 = "10.77.88.53";
    private static final String LAN_HOST_IP = "10.77.88.20";
    private static final String IP1 = "203.0.113.17";
    private static final String IP2 = "203.0.113.23";
    private static final String IP3 = "198.51.100.23";
    private static final String IP6_1 = "2001:db8:102:304::5a";
    private static final String IP6_FULL = "2001:0db8:0102:0304:0000:0000:0000:005a";
    private static final String IP6_UP = "2001:DB8:0102:0304:0000:0000:0000:005A";
    private static final String IP6_MAPPED = "::ffff:203.0.113.17";
    private static final String IP6_NAT64 = "64:ff9b::203.0.113.18";
    private static final String MAC1 = "02:1a:2b:3c:4d:5e";
    private static final String MAC1_DASH = "02-1A-2B-3C-4D-5E";
    private static final String MAC1_DOTTED = "021a.2b3c.4d5e";
    private static final String MAC2 = "02:1a:2b:3c:4d:5f";
    private static final String BSSID = "02:aa:bb:cc:dd:ee";
    private static final String DEVICE1 = "EBMARK-Device-Laptop-Alice";
    private static final String DEVICE2 = "EBMARK-Device-Phone-Bob";
    private static final String HOST1 = "EBMARK-laptop-alice";
    private static final String HOST_TARGET = "EBMARK-target.example";
    private static final String HOST_SEARCH = "EBMARK-dns-search.example";
    private static final String HOST_ZONE = "EBMARK-zone.example";
    private static final String USER1 = "EBMARK-User-Bob";
    private static final String USER2 = "EBMARK-User-Carol";
    private static final String SSID = "EBMARK-WLAN-7";
    private static final String LIST = "EBMARK-List-Name";
    private static final String SOURCE_HOST = "EBMARK-list-source.example";
    private static final String SERIAL = "EBMARK-SERIAL-001";
    private static final String DEVID = "EBMARK-DEV-001";
    private static final String REGISTRAR = "EBMARK-REGISTRAR";
    private static final String URL = "https://EBMARK-url.example/EBMARK-path?q=EBMARK-query#frag";
    private static final String EMAIL = "EBMARK-User-Bob@EBMARK-mail.example";
    private static final String RESOLVER = "EBMARK-Resolver";
    private static final String FILE1 = "EBMARK-client-1.ovpn";
    private static final String FILE2 = "EBMARK-ta.key";
    private static final String DHCP_UID = "EBMARK-DHCP-UID-1";

    private static final String[] SECRET_VALUES = {
            "EBMARK-PASSWORD-9f3a", "EBMARK-PASSWORD-XYZ", "EBMARK-BEARER-TOKEN", "EBMARKJWT",
            "EBMARK-PRIVATE-KEY-MATERIAL", "EBMARK-SYSTEM-TOKEN-1234567890", "EBMARK-JOURNAL-TOKEN",
            "EBMARK-KEY-FILE-MATERIAL", "EBMARK-ONLY-PEM-MATERIAL", "EBMARK-PSK-7", "EBMARK-LICENSE-KEY-2",
            "EBMARK-DEVICE-CREDENTIAL", "EBMARK-LICENSE-CREDENTIAL", "EBMARK-STATIC-KEY-MATERIAL"
    };

    private static final String[] PII_VALUES = {
            CLIENT_IP, GATEWAY, DNS1, LAN_HOST_IP, IP1, IP2, IP3, IP6_1, IP6_FULL, IP6_UP, IP6_MAPPED,
            IP6_NAT64, "203.0.113.18", MAC1, MAC1_DASH, MAC1_DOTTED, MAC2, BSSID, DEVICE1, DEVICE2, HOST1,
            HOST_TARGET, HOST_SEARCH, HOST_ZONE, USER1, USER2, SSID, LIST, SOURCE_HOST, SERIAL, DEVID,
            REGISTRAR, "EBMARK-url.example", "EBMARK-path", "EBMARK-query", "EBMARK-frag", "EBMARK-mail.example",
            RESOLVER, FILE1, FILE2, DHCP_UID, "EBMARK-DHCP-UID-1", "EBMARK-zone-description"
    };

    @Test
    void shortProfileContainsOnlySafeSummariesAndNoPiiOrSecrets() throws Exception {
        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SHORT, richFixture(), null);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        assertEquals(entries.size(), report.getFileCount());
        assertNoForbidden(entries, PII_VALUES);
        assertNoForbidden(entries, SECRET_VALUES);
        assertNoMarkers(entries, "EBMARK-");
        assertPreviewSafe(report, concat(PII_VALUES, SECRET_VALUES));
        assertFalse(previewText(report).contains("EBMARK-"), previewText(report));

        // no-PII entries included; summaries instead of raw content
        assertTrue(entries.containsKey(DiagnosticsReportService.PREFIX + "network-packet-info.log"));
        assertTrue(entries.containsKey(DiagnosticsReportService.NETTY_POOL_ENTRY));
        String status = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        assertTrue(status.contains("date: 2026-12-31"), status);
        assertTrue(status.contains("version: 4.6.14"), status);
        assertTrue(status.contains("timezone: Europe/Berlin"), status);
        assertTrue(status.contains("services_active: 2"), status);
        assertTrue(status.contains("services_inactive: 0"), status);
        assertTrue(status.contains("memory_total_kib: 2048000"), status);
        assertTrue(status.contains("link_up: true"), status);
        assertTrue(status.contains("ipv4_present: true"), status);
        assertTrue(status.contains("ipv6_present: true"), status);
        assertTrue(status.contains("default_routes_v4: 1"), status);
        assertTrue(status.contains("default_routes_v6: 1"), status);
        assertTrue(status.contains("registration_state: REGISTERED"), status);
        assertTrue(status.contains("license_type: LIFETIME"), status);
        assertTrue(status.contains("local_mode: false"), status);
        assertTrue(status.contains("serial_available: true"), status);
        assertTrue(status.contains("openvpn_entries: 2"), status);
        assertTrue(status.contains("raw_content: withheld"), status);
        assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "devices.json")).contains("total: 2"));
        assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "dns-settings.json")).contains("resolvers: 2"));
        assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "iptables.txt")).contains("chains: 1"));
        assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "custom-list-diagnostics.tsv")).contains("UNIVERSAL_RULE\t1"));
        assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "tasks-stats.json")).contains("tasks: 2"));

        // withheld matrix entries and reasons
        assertStatus(report, "eblocker-status.log", SectionStatus.Status.SUMMARY);
        assertStatus(report, "devices.json", SectionStatus.Status.SUMMARY);
        assertStatus(report, "journal_catalog.log", SectionStatus.Status.WITHHELD);
        assertStatus(report, "last.txt", SectionStatus.Status.WITHHELD);
        assertStatus(report, "apt/history.log", SectionStatus.Status.WITHHELD);
        assertStatus(report, "sysstat/sa01", SectionStatus.Status.WITHHELD);
        assertStatus(report, "unknown.bin", SectionStatus.Status.WITHHELD);
        assertStatus(report, "private.key", SectionStatus.Status.WITHHELD);
        assertStatus(report, "only-pem.log", SectionStatus.Status.WITHHELD);
        assertStatus(report, "network-packet-info.log", SectionStatus.Status.INCLUDED);
        assertReason(report, "eblocker-diagnostics-report/journal_catalog.log", SectionPlanner.REASON_WITHHELD);
        assertReason(report, "eblocker-diagnostics-report/sysstat/sa01", SectionPlanner.REASON_WITHHELD);
        assertReason(report, "eblocker-diagnostics-report/unknown.bin", SectionPlanner.REASON_UNCLASSIFIED);
        assertReason(report, "eblocker-diagnostics-report/private.key", SectionPlanner.REASON_KEY_MATERIAL);
        assertReason(report, "eblocker-diagnostics-report/only-pem.log", SectionPlanner.REASON_KEY_MATERIAL);
        assertFalse(report.getManifest().getWithheld().stream()
                .anyMatch(w -> SectionPlanner.REASON_PENDING_REDACTION.equals(w.getReason())));
        assertTrue(report.getManifest().getRedactionCounts().get("secrets") > 0);
    }

    @Test
    void supportProfileRedactsEverythingPiiWithConsistentTokensAndCuratedLogs() throws Exception {
        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, richFixture(), CLIENT_IP);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        assertEquals(entries.size(), report.getFileCount());
        assertNoForbidden(entries, PII_VALUES);
        assertNoForbidden(entries, SECRET_VALUES);
        assertNoMarkers(entries, "EBMARK-");
        assertPreviewSafe(report, PII_VALUES);
        assertPreviewSafe(report, SECRET_VALUES);
        assertFalse(previewText(report).contains("EBMARK-"), previewText(report));

        // Log excerpts capped at 500 lines in SUPPORT
        String journal = text(entries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        assertTrue(journal.lines().count() <= 500, "journal lines " + journal.lines().count());
        assertTrue(journal.contains("ERROR early"), "early ERROR line should be curated in");
        assertFalse(journal.contains("INFO filler line 10\n"));
        assertFalse(journal.contains("filler line 149\n"));
        String systemLog = text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY));
        assertTrue(systemLog.lines().count() <= 500, "system log lines " + systemLog.lines().count());
        assertTrue(systemLog.contains("ERROR early system"));
        assertFalse(systemLog.contains("[excluded-secret]"));

        // Manifest records curation metadata
        SectionStatus journalSection = section(report, "eblocker-diagnostics-report/journal_catalog.log");
        assertEquals(Integer.valueOf(650), journalSection.getOriginalLines());
        assertEquals(Integer.valueOf(500), journalSection.getLineLimit());
        assertEquals("tail+severity", journalSection.getCuration());
        assertTrue(journalSection.getIncludedLines() <= 500);
        SectionStatus aptSection = section(report, "eblocker-diagnostics-report/apt/history.log");
        assertEquals("tail", aptSection.getCuration());
        assertEquals(Integer.valueOf(500), aptSection.getLineLimit());

        // Matrix statuses
        assertStatus(report, "eblocker-status.log", SectionStatus.Status.REDACTED);
        assertStatus(report, "devices.json", SectionStatus.Status.REDACTED);
        assertStatus(report, "dns-settings.json", SectionStatus.Status.REDACTED);
        assertStatus(report, "dns-state.json", SectionStatus.Status.REDACTED);
        assertStatus(report, "iptables.txt", SectionStatus.Status.REDACTED);
        assertStatus(report, "ip6tables.txt", SectionStatus.Status.REDACTED);
        assertStatus(report, "dhcpd.leases", SectionStatus.Status.REDACTED);
        assertStatus(report, "journal_catalog.log", SectionStatus.Status.REDACTED);
        assertStatus(report, "last.txt", SectionStatus.Status.REDACTED);
        assertStatus(report, "openvpn.log", SectionStatus.Status.REDACTED);
        assertStatus(report, "apt/history.log", SectionStatus.Status.REDACTED);
        assertStatus(report, "unknown.bin", SectionStatus.Status.WITHHELD);
        assertStatus(report, "sysstat/sa01", SectionStatus.Status.WITHHELD);
        assertStatus(report, "apt/term.log.1.gz", SectionStatus.Status.WITHHELD);
        assertStatus(report, "private.key", SectionStatus.Status.WITHHELD);
        assertStatus(report, "only-pem.log", SectionStatus.Status.WITHHELD);
        assertReason(report, "eblocker-diagnostics-report/unknown.bin", SectionPlanner.REASON_UNCLASSIFIED);
        assertReason(report, "eblocker-diagnostics-report/sysstat/sa01", SectionPlanner.REASON_WITHHELD);
        assertReason(report, "eblocker-diagnostics-report/apt/term.log.1.gz", SectionPlanner.REASON_WITHHELD);
        assertReason(report, "eblocker-diagnostics-report/private.key", SectionPlanner.REASON_KEY_MATERIAL);

        // Status header/roles and token consistency
        String status = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        assertTrue(status.contains("Created by: client-1"), status);
        assertTrue(status.contains("Gateway: gw-1"), status);
        assertTrue(status.contains("nameserver dns-1"), status);
        assertTrue(status.contains("default via gw-1"), status);
        assertTrue(status.contains("host-"), status);
        assertTrue(status.contains("device-1"), status);
        assertTrue(status.contains("user-1"), status);

        JsonNode devices = new ObjectMapper().readTree(entries.get(DiagnosticsReportService.PREFIX + "devices.json"));
        String deviceToken = devices.get(0).get("name").asText();
        assertTrue(deviceToken.startsWith("device-"), deviceToken);
        assertTrue(devices.get(0).get("id").asText().startsWith("devid-"));
        assertTrue(devices.get(0).get("ipAddresses").get(0).asText().matches("net-\\d+-host-\\d+"));
        assertTrue(devices.get(0).get("hardwareAddress").asText().matches("mac-\\d+"));
        assertTrue(devices.get(0).get("hostname").asText().matches("host-\\d+"));
        assertTrue(devices.get(0).get("assignedUser").asText().matches("user-\\d+"));
        assertTrue(devices.get(0).get("serial").asText().matches("serial-\\d+"));
        assertFalse(devices.get(0).has("unknownDeviceField"));
        assertEquals(deviceToken, tokenIn(status, deviceToken));
        String ipToken = devices.get(0).get("ipAddresses").get(0).asText();
        String journalText = text(entries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        assertTrue(journalText.contains(ipToken), "same IPv4 token in journal: " + ipToken);
        String iptables = text(entries.get(DiagnosticsReportService.PREFIX + "iptables.txt"));
        assertTrue(iptables.contains(ipToken), "same IPv4 token in iptables");
        // same subnet addresses share net token, different host index
        Matcher subnetMatcher = Pattern.compile("net-(\\d+)-host-(\\d+)").matcher(journalText);
        Map<String, String> netByHost = new LinkedHashMap<>();
        while (subnetMatcher.find()) {
            netByHost.putIfAbsent(subnetMatcher.group().substring(subnetMatcher.group().indexOf("-host-")),
                    subnetMatcher.group().substring(0, subnetMatcher.group().indexOf("-host-")));
        }
        assertTrue(journalText.contains("net-"), journalText);
        // token for IP1 in journal matches devices; and a different address in same /24 shares net prefix
        String ip2Token = devices.get(1).get("ipAddresses").get(0).asText();
        assertTrue(ip2Token.matches("net-\\d+-host-\\d+"), ip2Token);
        assertEquals(ipToken.substring(0, ipToken.indexOf("-host-")),
                ip2Token.substring(0, ip2Token.indexOf("-host-")), "same /24 shares net token");

        // Address whitespace / token leakage checks in curated log
        assertTrue(journalText.contains("net-"), "journal has net tokens");
        assertTrue(journalText.contains("ssid-"), "journal has ssid token");
        assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "iptables.txt")).contains("net-"));

        // Counters include all classes
        Map<String, Integer> counts = report.getManifest().getRedactionCounts();
        for (String key : new String[]{"url", "ipv6", "ipv4", "net", "mac", "bssid", "email", "host", "device",
                "user", "ssid", "serial", "devid", "client", "gateway", "dns", "resolver", "list", "file",
                "secrets", "fields_dropped"}) {
            assertTrue(counts.get(key) > 0, key + " count " + counts);
        }
        assertTrue(report.getWarnings().stream().anyMatch(w -> w.contains("500 lines")));
    }

    @Test
    void detailProfileKeepsRawPiiButRemovesSecretsIncludingCredentials() throws Exception {
        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.DETAIL, richFixture(), CLIENT_IP);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        assertNoForbidden(entries, SECRET_VALUES);
        assertNoForbidden(entries, new String[]{"BEGIN RSA PRIVATE KEY", "BEGIN PRIVATE KEY", "BEGIN OpenVPN Static"});
        assertPreviewSafe(report, SECRET_VALUES);
        assertFalse(previewText(report).contains("EBMARK-"), previewText(report));
        assertFalse(text(entries.get(DiagnosticsReportBuilder.MANIFEST_ENTRY)).contains("EBMARK-"));
        assertFalse(text(entries.get(DiagnosticsReportBuilder.README_ENTRY)).contains("EBMARK-"));
        // raw PII stays in DETAIL
        String status = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        assertTrue(status.contains(DEVICE1));
        assertTrue(status.contains(IP1));
        assertTrue(status.contains(CLIENT_IP));
        assertTrue(status.contains("[excluded-secret]"));
        assertTrue(text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY)).contains(DEVICE1));
        assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "private.key"));
        assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "only-pem.log"));
        assertStatus(report, "unknown.bin", SectionStatus.Status.UNCLASSIFIED);
        assertStatus(report, "sysstat/sa01", SectionStatus.Status.INCLUDED);
        assertStatus(report, "eblocker-status.log", SectionStatus.Status.REDACTED);
        assertTrue(report.getManifest().getRedactionCounts().get("secrets") > 0);
        assertEquals(0, report.getManifest().getRedactionCounts().get("ipv4"));
    }

    @Test
    void verificationFailureWithholdsSectionFailClosedWithoutLeaking() throws Exception {
        List<DiagnosticsReportBuilder.RawEntry> fixture = richFixture();
        DiagnosticsReportBuilder.EntryVerifier failingDevices = (relativePath, content, profile, ctx, token, known) -> {
            if ("devices.json".equals(relativePath)) {
                return false;
            }
            return RedactionVerifier.check(relativePath, content, profile, ctx, token, known).isClean();
        };
        DiagnosticsReportBuilder.BuiltReport report = DiagnosticsReportBuilder.build(DiagnosticsProfile.SUPPORT,
                "report-fail", "2026-12-31T12:00:00Z", SYSTEM_TOKEN, fixture, CLIENT_IP, failingDevices);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "devices.json"));
        SectionStatus devices = section(report, "eblocker-diagnostics-report/devices.json");
        assertEquals(SectionStatus.Status.WITHHELD, devices.getStatus());
        assertEquals(0, devices.getBytes());
        assertNull(devices.getSha256());
        assertTrue(devices.getRedactions().isEmpty());
        assertReason(report, "eblocker-diagnostics-report/devices.json", SectionPlanner.REASON_VERIFICATION_FAILED);
        assertTrue(report.getWarnings().stream().anyMatch(w -> w.contains("erification failed") && w.contains("1")));
        long verificationFailed = report.getManifest().getWithheld().stream()
                .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason()))
                .count();
        assertEquals(1, verificationFailed);
        // Rolled-back section contributes no counters, but later sections still redact consistently.
        assertTrue(report.getManifest().getRedactionCounts().get("device") > 0);
        assertTrue(report.getManifest().getRedactionCounts().get("ipv4") > 0);
        assertNoForbidden(entries, PII_VALUES);
        assertNoForbidden(entries, SECRET_VALUES);
        assertNoMarkers(entries, "EBMARK-");
        assertFalse(previewText(report).contains("EBMARK-"));
        assertNoMarkerInZipBytes(report.getZipBytes(), "EBMARK-");
    }

    @Test
    void verificationFailureOnSummaryWithholdsSummary() throws Exception {
        DiagnosticsReportBuilder.EntryVerifier failingStatus = (relativePath, content, profile, ctx, token, known) ->
                !"eblocker-status.log".equals(relativePath)
                        && RedactionVerifier.check(relativePath, content, profile, ctx, token, known).isClean();
        DiagnosticsReportBuilder.BuiltReport report = DiagnosticsReportBuilder.build(DiagnosticsProfile.SHORT,
                "report-fail2", "2026-12-31T12:00:00Z", SYSTEM_TOKEN, richFixture(), CLIENT_IP, failingStatus);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        assertReason(report, "eblocker-diagnostics-report/eblocker-status.log",
                SectionPlanner.REASON_VERIFICATION_FAILED);
    }

    @Test
    void outputIsDeterministicForSameInputs() throws Exception {
        List<DiagnosticsReportBuilder.RawEntry> fixture = richFixture();
        DiagnosticsReportBuilder.BuiltReport first = DiagnosticsReportBuilder.build(DiagnosticsProfile.SUPPORT,
                "report-same", "2026-12-31T12:00:00Z", SYSTEM_TOKEN, fixture, CLIENT_IP);
        DiagnosticsReportBuilder.BuiltReport second = DiagnosticsReportBuilder.build(DiagnosticsProfile.SUPPORT,
                "report-same", "2026-12-31T12:00:00Z", SYSTEM_TOKEN, fixture, CLIENT_IP);
        assertArrayEquals(first.getZipBytes(), second.getZipBytes());
        assertArrayEquals(JsonHttpSerializer.standard().serialize(first.getManifest()),
                JsonHttpSerializer.standard().serialize(second.getManifest()));
        assertEquals(first.getManifest().getManifestSha256(), second.getManifest().getManifestSha256());
        assertEquals(first.getWarnings(), second.getWarnings());
    }

    @Test
    void independentReviewProbeLeaksAreFixedEndToEnd() throws Exception {
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(entry("devices.json", "[{\"id\":\"EBMARK-DEV-001\",\"name\":\"EBMARK-Device-Laptop-Alice\","
                + "\"hostname\":\"EBMARK-laptop-alice\",\"assignedUser\":\"EBMARK-User-Bob\","
                + "\"hardwareAddress\":\"02:1a:2b:3c:4d:5e\",\"ipAddresses\":[\"203.0.113.17\"]}]"));
        fixture.add(entry("journal_catalog.log", ""
                + "Dec 31 12:00:00 EBMARK-laptop-alice: kernel: device EBMARK-Device-Laptop-Alice. "
                + "user EBMARK-User-Bob\n"
                + "Dec 31 12:00:01 host EBMARK-target.localdomain started\n"
                + "Dec 31 12:00:02 wlan0: SSID EBMARK-WLAN-7\n"
                + "Dec 31 12:00:03 host EBMARK-target.network and EBMARK-target.example2 and "
                + "/tmp/EBMARK-target.example/x and /www.example.com/path\n"
                + "Dec 31 12:00:04 EBMARK-Device-Laptop-Alice_x EBMARK-laptop-alice-suffix "
                + "EBMARK-WLAN-7 (SSID EBMARK-WLAN-7) guest: admin.\n"
                + "Dec 31 12:00:05 EBMARK-laptop-alice, next\n"));
        fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\nGateway: 10.77.88.1\n"
                + "deviceName=EBMARK-Device-Laptop-Alice\n"));
        fixture.add(entry("last.txt", "EBMARK-User-Bob pts/0 203.0.113.17 Thu Dec 31 12:00 still logged in\n"
                + "root tty1 Thu Dec 31 11:00 - 11:30 (00:30)\n"));
        fixture.add(entry("unknown.bin", "EBMARK-UNKNOWN\n"));

        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, CLIENT_IP);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        assertNoMarkers(entries, "EBMARK-");
        assertNoMarkerInZipBytes(report.getZipBytes(), "EBMARK-");
        assertFalse(previewText(report).contains("EBMARK-"), previewText(report));
        assertFalse(text(entries.get(DiagnosticsReportBuilder.MANIFEST_ENTRY)).contains("EBMARK-"));
        assertFalse(text(entries.get(DiagnosticsReportBuilder.README_ENTRY)).contains("EBMARK-"));
        assertEquals(0, report.getManifest().getWithheld().stream()
                .filter(w -> !SectionPlanner.REASON_UNCLASSIFIED.equals(w.getReason())).count());
        SectionStatus journal = section(report, "eblocker-diagnostics-report/journal_catalog.log");
        assertEquals(SectionStatus.Status.REDACTED, journal.getStatus());
        String journalText = text(entries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        assertTrue(journalText.contains("host-"), journalText);
        assertTrue(journalText.contains("device-1"), journalText);
        assertTrue(journalText.contains("ssid-1"), journalText);
        // guest/admin are not in this fixture's structured sources, so the bare words are not expected
        // to be tokenized; only discovered values are required to be replaced.
        for (String leaked : new String[]{"EBMARK-laptop-alice", "EBMARK-Device-Laptop-Alice",
                "EBMARK-target.localdomain", "EBMARK-target.network", "EBMARK-target.example2",
                "EBMARK-WLAN-7", "EBMARK-User-Bob", "localdomain", "www.example.com"}) {
            assertFalse(journalText.contains(leaked), leaked + " leaked in " + journalText);
        }
    }

    @Test
    void genericDirectoryAndResolverLabelsDoNotWithholdRealisticSections() throws Exception {
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        for (DiagnosticsReportBuilder.RawEntry raw : richFixture()) {
            String content = new String(raw.getContent(), StandardCharsets.UTF_8);
            if ("eblocker-status.log".equals(raw.getRelativePath())) {
                content += "\nOpenVPN server directory (/etc/openvpn):\n"
                        + "/etc/openvpn/:\n"
                        + "/etc/openvpn/client/:\n"
                        + "/etc/openvpn/server/:\n"
                        + "-rw------- 1 root root 1234 Dec 31 12:00 client.ovpn\n"
                        + "nameservers monitor factor torrent dhcp tor client server\n"
                        + "custom secure dot doh plain tcp udp round_robin random cloudflare quad9\n";
            } else if ("dns-settings.json".equals(raw.getRelativePath())) {
                content = content.replace("\"defaultResolver\":\"" + RESOLVER + "\"",
                        "\"defaultResolver\":\"doh\"");
                content = content.replace("\"resolverConfigs\":{",
                        "\"resolverConfigs\":{\"dhcp\":{\"nameServers\":[]},"
                                + "\"tor\":{\"nameServers\":[]},\"custom\":{\"nameServers\":[]},"
                                + "\"secure\":{\"nameServers\":[]},\"dot\":{\"nameServers\":[]},"
                                + "\"doh\":{\"nameServers\":[]},");
                content = content.replace("\"secureDns\":{",
                        "\"secureDns\":{\"plainMode\":\"random\",\"dotMode\":\"round_robin\","
                                + "\"dohMode\":\"default\",");
            } else if ("dns-state.json".equals(raw.getRelativePath())) {
                content = content.replace("\"resolverByDeviceId\":{\"" + DEVID + "\":\"" + RESOLVER + "\"}",
                        "\"resolverByDeviceId\":{\"" + DEVID + "\":\"custom\"}");
            } else if ("devices.json".equals(raw.getRelativePath())) {
                content = content.replace("\"vendor\":\"Acme\"", "\"vendor\":\"CUSTOM\"");
            }
            fixture.add(entry(raw.getRelativePath(), content));
        }
        fixture.add(entry("custom-list-diagnostics.tsv",
                "id\tname\ttype\tcategory\tformat\tenabled\tupdate_status\tupdate_error\tsource_host\t"
                        + "bytes\tlines\tblank_lines\tcandidate_rules\tsampled_rules\trecognized_sampled_rules\t"
                        + "wildcard_only_lines\tfinding\tinspection_error\n"
                        + "1013\tEBMARK-List-Name\tPATTERN\tCUSTOM\tEASYLIST\ttrue\tREADY\t"
                        + "update failed for EBMARK-target.example\tEBMARK-list-source.example\t10\t5\t1\t3\t"
                        + "0\t0\t1\tUNIVERSAL_RULE\t\n"));

        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, CLIENT_IP);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        assertEquals(0, report.getManifest().getWithheld().stream()
                .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason())).count(),
                "generic labels must not withhold: " + report.getManifest().getWithheld());
        assertStatus(report, "eblocker-status.log", SectionStatus.Status.REDACTED);
        assertStatus(report, "dns-settings.json", SectionStatus.Status.REDACTED);
        assertStatus(report, "dns-state.json", SectionStatus.Status.REDACTED);
        assertStatus(report, "custom-list-diagnostics.tsv", SectionStatus.Status.REDACTED);
        assertStatus(report, "journal_catalog.log", SectionStatus.Status.REDACTED);
        assertStatus(report, "devices.json", SectionStatus.Status.REDACTED);
        assertNoMarkers(entries, "EBMARK-");
        assertNoForbidden(entries, PII_VALUES);
        String dns = text(entries.get(DiagnosticsReportService.PREFIX + "dns-settings.json"));
        assertTrue(dns.contains("nameServers"), dns);
        assertTrue(dns.contains("\"transport\":\"DOH\""), dns);
        assertTrue(dns.contains("\"plainMode\":\"random\""), dns);
        assertTrue(dns.contains("\"dotMode\":\"round_robin\""), dns);
        assertTrue(dns.contains("\"dohMode\":\"default\""), dns);
        assertFalse(dns.contains(RESOLVER), dns);
        String status = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        assertTrue(status.contains("nameservers"), status);
        assertTrue(status.contains("client server"), status);
        assertTrue(status.contains("custom secure dot doh plain tcp udp round_robin random cloudflare quad9"),
                status);
        String journal = text(entries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        assertTrue(journal.contains("client-hostname"), journal);
        String devices = text(entries.get(DiagnosticsReportService.PREFIX + "devices.json"));
        assertTrue(devices.contains("\"vendor\":\"CUSTOM\""), devices);
        String tsv = text(entries.get(DiagnosticsReportService.PREFIX + "custom-list-diagnostics.tsv"));
        assertTrue(tsv.contains("\tCUSTOM\t"), tsv);
        assertTrue(tsv.contains("\tUNIVERSAL_RULE\t"), tsv);
        assertFalse(tsv.contains("EBMARK-"), tsv);
    }

    @Test
    void malformedStructuredEntriesAreWithheldFailClosedEndToEnd() throws Exception {
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(entry("devices.json", "[{\"id\":\"EBMARK-DEV-001\",\"name\":\"EBMARK-Device-Laptop-Alice\","
                + "\"assignedUser\":\"EBMARK-User-Bob\""));
        fixture.add(entry("dns-settings.json", "{\"resolverConfigs\": {"));
        fixture.add(entry("dns-state.json", "not-json EBMARK-Device-Laptop-Alice"));
        fixture.add(entry("tasks-stats.json", "{broken EBMARK-User-Bob"));
        fixture.add(entry("tasks-log.json", ""));
        fixture.add(entry("custom-list-diagnostics.tsv", "id\tname\n1\tEBMARK-List\tbroken-extra-column\n"));
        fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\ndeviceName=EBMARK-Device-Laptop-Alice\n"));
        fixture.add(entry("journal_catalog.log", "Dec 31 host EBMARK-target.localdomain 203.0.113.17 for user EBMARK-User-Bob\n"));

        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, CLIENT_IP);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        for (String path : new String[]{"devices.json", "dns-settings.json", "dns-state.json",
                "tasks-stats.json", "tasks-log.json", "custom-list-diagnostics.tsv"}) {
            String entryPath = DiagnosticsReportService.PREFIX + path;
            assertFalse(entries.containsKey(entryPath), path + " must not be included");
            SectionStatus status = section(report, entryPath);
            assertEquals(SectionStatus.Status.WITHHELD, status.getStatus(), path);
            assertEquals(0, status.getBytes(), path);
            assertNull(status.getSha256(), path);
            assertTrue(status.getRedactions().isEmpty(), path);
            assertReason(report, entryPath, SectionPlanner.REASON_VERIFICATION_FAILED);
        }
        assertNoMarkers(entries, "EBMARK-");
        assertNoMarkerInZipBytes(report.getZipBytes(), "EBMARK-");
        assertFalse(previewText(report).contains("EBMARK-"));
        assertTrue(report.getWarnings().stream().anyMatch(w -> w.contains("erification failed") && w.contains("6")),
                report.getWarnings().toString());
        // SHORT summaries for malformed JSON are safe parse_error summaries, never raw content.
        DiagnosticsReportBuilder.BuiltReport shortReport = build(DiagnosticsProfile.SHORT, fixture, CLIENT_IP);
        Map<String, byte[]> shortEntries = readZip(shortReport.getZipBytes());
        assertNoMarkers(shortEntries, "EBMARK-");
        assertFalse(previewText(shortReport).contains("EBMARK-"));
        assertTrue(text(shortEntries.get(DiagnosticsReportService.PREFIX + "devices.json"))
                .contains("parse_error: true"));
    }

    // ---- synthetic fixture ----

    private static List<DiagnosticsReportBuilder.RawEntry> richFixture() {
        List<DiagnosticsReportBuilder.RawEntry> entries = new ArrayList<>();
        entries.add(entry("eblocker-status.log", richStatusLog()));
        entries.add(entry("devices.json", "[{\"id\":\"" + DEVID + "\",\"name\":\"" + DEVICE1 + "\","
                + "\"hostname\":\"" + HOST1 + "\",\"vendor\":\"Acme\",\"enabled\":true,\"paused\":false,"
                + "\"isOnline\":true,\"hardwareAddress\":\"" + MAC1 + "\","
                + "\"ipAddresses\":[\"" + IP1 + "\",\"" + IP6_1 + "\",\"" + IP6_MAPPED + "\"],"
                + "\"assignedUser\":\"" + USER1 + "\",\"serial\":\"" + SERIAL + "\","
                + "\"unknownDeviceField\":\"EBMARK-UNKNOWN-DEVICE-FIELD\"},"
                + "{\"id\":\"EBMARK-DEV-002\",\"name\":\"" + DEVICE2 + "\",\"hostname\":\"EBMARK-phone-bob\","
                + "\"enabled\":true,\"paused\":true,\"isOnline\":false,\"vendor\":\"Acme\","
                + "\"hardwareAddress\":\"" + MAC2 + "\",\"ipAddresses\":[\"" + IP2 + "\",\"" + IP3 + "\"],"
                + "\"assignedUser\":7,\"unknownFlag\":true}]"));
        entries.add(entry("dns-settings.json", "{\"defaultResolver\":\"" + RESOLVER + "\","
                + "\"secureDns\":{\"transport\":\"DOH\",\"provider\":\"EBMARK-Provider\","
                + "\"dohServers\":[\"" + URL + "\",\"" + DNS1 + "\"],\"unknownSecure\":\"EBMARK-SEC\"},"
                + "\"resolverConfigs\":{\"" + RESOLVER + "\":{\"nameServers\":[{\"protocol\":\"UDP\","
                + "\"address\":\"" + DNS1 + "\",\"port\":53}],\"options\":{\"bind_host\":\"" + LAN_HOST_IP + "\"}},"
                + "\"EBMARK-Resolver-2\":{\"nameServers\":[{\"protocol\":\"TCP\",\"address\":\"" + IP6_1 + "\",\"port\":853}]}},"
                + "\"resolverConfigNameByIp\":{\"" + DNS1 + "\":\"" + RESOLVER + "\"},"
                + "\"localDnsRecords\":[{\"builtin\":false,\"hidden\":false,\"name\":\"" + HOST_TARGET + "\","
                + "\"ipAddress\":\"" + IP1 + "\",\"ip6Address\":\"" + IP6_1 + "\",\"vpnIpAddress\":null},"
                + "{\"builtin\":true,\"hidden\":false,\"name\":\"" + HOST1 + "\",\"ipAddress\":\"" + LAN_HOST_IP + "\"}],"
                + "\"localDnsZones\":[{\"enabled\":true,\"zone\":\"" + HOST_ZONE + "\","
                + "\"targetAddress\":\"" + IP3 + "\",\"description\":\"EBMARK-zone-description\","
                + "\"port\":53,\"interfaceName\":\"eth0\",\"allowTor\":false,\"allowVpn\":true}],"
                + "\"filteredPeers\":[\"" + MAC1 + "\",\"" + IP1 + "\",\"device:021a2b3c4d5e\"],"
                + "\"filteredPeersDefaultAllow\":[],\"accessDeniedIp\":\"" + IP2 + "\","
                + "\"vpnSubnetIp\":\"10.77.88.0\",\"vpnSubnetNetmask\":\"255.255.255.0\",\"raw\":\"EBMARK-RAW\"}"));
        entries.add(entry("dns-state.json", "{\"enabled\":true,\"resolverByDeviceId\":{\"" + DEVID + "\":\""
                + RESOLVER + "\"}}"));
        entries.add(entry("iptables.txt", "*filter\n:INPUT ACCEPT [0:0]\n"
                + "-A INPUT -s " + IP1 + " -m mac --mac-source " + MAC1 + " -j ACCEPT\n"
                + "-A INPUT -s 203.0.113.0/24 -d " + IP2 + " -j ACCEPT\n"
                + "-A FORWARD -s " + GATEWAY + " -j DROP\nCOMMIT\n"));
        entries.add(entry("ip6tables.txt", "*filter\n:INPUT ACCEPT [0:0]\n"
                + "-A INPUT -s " + IP6_1 + "/64 -j ACCEPT\n"
                + "-A INPUT -s " + IP6_FULL + " -j ACCEPT\n"
                + "-A INPUT -s " + IP6_UP + " -j ACCEPT\n"
                + "-A INPUT -s fe80::1%eth0 -j ACCEPT\nCOMMIT\n"));
        entries.add(entry("dhcpd.leases", "lease " + IP1 + " {\n"
                + "  starts 2026/12/31 12:00:00;\n"
                + "  hardware ethernet " + MAC1 + ";\n"
                + "  client-hostname \"" + HOST1 + "\";\n"
                + "  uid \"" + DHCP_UID + "\";\n}\n"));
        entries.add(entry("journal_catalog.log", richJournal()));
        entries.add(entry("last.txt", USER1 + " pts/0 " + IP1 + " Thu Dec 31 12:00 still logged in\n"
                + USER1 + " pts/1 " + HOST1 + " Thu Dec 31 11:00 - 11:30 (00:30)\n"
                + "root     tty1                      Thu Dec 31 10:00 - 10:30 (00:30)\n"
                + "reboot   system boot 6.1.0-eblocker  Thu Dec 31 09:00 still running\n"));
        entries.add(entry("openvpn.log", "Dec 31 12:00:00 host openvpn[123]: " + USER1 + " authenticated from " + IP1
                + " via " + IP6_1 + " file /etc/openvpn/" + FILE1 + " url " + URL + "\n"));
        entries.add(entry("certificate-validator.log", "Dec 31 12:00:00 certvalidator: cert for " + HOST_TARGET
                + " from " + IP2 + " user " + USER1 + "\n"));
        entries.add(entry("filter-service-warnings.log", "Dec 31 12:00:00 warn " + DEVICE1 + " " + IP1 + " "
                + HOST_TARGET + "\nDec 31 12:00:01 warn second line\n"));
        entries.add(entry("dns-service-errors.log", "Dec 31 12:00:00 dns error for " + HOST1 + " " + IP6_1 + "\n"));
        entries.add(entry("known-filter-failures.log", "Dec 31 12:00:00 filter failure " + URL + " " + IP1 + "\n"));
        entries.add(entry("known-application-failures.log", "Dec 31 12:00:00 app failure " + USER1 + " " + MAC1 + "\n"));
        entries.add(entry("filter-runtime-status.txt", "UTC: 2026-12-31T12:00:00Z\nICAP JVM flags: -Xmx512m\n"
                + "Device detection Redis subscribers: " + HOST1 + "\n"));
        entries.add(entry("install-eblocker-updates.log", "update from " + URL + " host " + HOST_TARGET + " " + IP1 + "\n"));
        entries.add(entry("install-eblocker-updates.errors.log", "update error " + IP2 + " " + USER1 + "\n"));
        entries.add(entry("recover-eblocker-updates.log", "recover " + DEVICE1 + " " + MAC2 + "\n"));
        entries.add(entry("recover-eblocker-updates.errors.log", "recover error " + HOST1 + "\n"));
        StringBuilder apt = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            apt.append("2026-12-31 apt line ").append(i);
            if (i == 0) {
                apt.append(" ERROR apt failure ").append(DEVICE1).append(' ').append(URL);
            }
            if (i == 590) {
                apt.append(" host ").append(HOST_TARGET).append(' ').append(IP1).append(" user ").append(USER1);
            }
            apt.append('\n');
        }
        entries.add(entry("apt/history.log", apt.toString()));
        entries.add(entry("apt/term.log", "Terminal log " + HOST1 + " " + IP2 + " " + USER1 + "\n"));
        entries.add(new DiagnosticsReportBuilder.RawEntry("apt/term.log.1.gz",
                new byte[]{0x1f, (byte) 0x8b, 0x08, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x03, 0x00}));
        entries.add(new DiagnosticsReportBuilder.RawEntry("sysstat/sa01",
                ("EBMARK-SYSSTAT-RAW " + IP1 + "\n").getBytes(StandardCharsets.UTF_8)));
        entries.add(entry("tasks-stats.json", "{\"EBMARK-Task-1\":{\"success\":true,\"duration\":5},"
                + "\"EBMARK-Task-2\":{\"success\":false,\"error\":\"failed " + URL + " " + IP1 + "\"}}"));
        entries.add(entry("tasks-log.json", "{\"EBMARK-Task-2\":[{\"success\":false,\"error\":\"failed for "
                + DEVICE1 + " " + IP2 + "\",\"startTime\":1}]}"));
        entries.add(entry("events.log", "[2026-12-31T12:00:00Z] DEVICE_FOUND {deviceName=" + DEVICE1 + ", ip=" + IP1
                + ", user=" + USER1 + ", url=" + URL + "}\n"
                + "[2026-12-31T12:01:00Z] SERVER_ICAP_SERVER_STARTED {}\n"));
        entries.add(entry("custom-list-diagnostics.tsv", "id\tname\ttype\tcategory\tformat\tenabled\tupdate_status\t"
                + "update_error\tsource_host\tbytes\tlines\tblank_lines\tcandidate_rules\tsampled_rules\t"
                + "recognized_sampled_rules\twildcard_only_lines\tfinding\tinspection_error\tunknownColumn\n"
                + "1013\t" + LIST + "\tPATTERN\tADS\tEASYLIST\ttrue\tREADY\tupdate failed for " + HOST_TARGET
                + "\t" + SOURCE_HOST + "\t10\t5\t1\t3\t0\t0\t1\tUNIVERSAL_RULE\t\tEBMARK-EXTRA\n"));
        entries.add(entry("network-packet-info.log", "Ip:\n    1 total packets received\n"));
        entries.add(entry("netty-pool.txt", "heap arena(s): 1\n"));
        entries.add(entry("unknown.bin", "RAW-UNKNOWN-MARKER-42 EBMARK-UNKNOWN-DATA " + IP1 + "\n"));
        entries.add(entry("private.key", "-----BEGIN PRIVATE KEY-----\nEBMARK-KEY-FILE-MATERIAL\n-----END PRIVATE KEY-----\n"));
        entries.add(entry("only-pem.log", "-----BEGIN PRIVATE KEY-----\nEBMARK-ONLY-PEM-MATERIAL\n-----END PRIVATE KEY-----\n"));
        entries.add(entry("eblocker-system.log", richSystemLog()));
        return entries;
    }

    private static DiagnosticsReportBuilder.RawEntry entry(String path, String content) {
        return new DiagnosticsReportBuilder.RawEntry(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static String richStatusLog() {
        return "#################################\n"
                + "Automated eBlocker diagnostics report\n"
                + "Date: 2026-12-31\n"
                + "Uptime: 12:00:00 up 3 days, 2:10, 1 user, load average: 0.10, 0.20, 0.30\n"
                + "Created by: " + CLIENT_IP + "\n"
                + "#################################\n"
                + "List of services running:\n"
                + "#################################\n"
                + "● eblocker-icap.service - eBlocker ICAP Server\n"
                + "     Active: active (running) since Thu 2026-12-31 09:00:00 UTC\n"
                + "● squid.service - Squid Web Proxy\n"
                + "     Active: inactive (dead)\n"
                + "#################################\n"
                + "System status:\n"
                + "#################################\n"
                + "RAM:\n"
                + "MemTotal:        2048000 kB\n"
                + "MemFree:          512000 kB\n"
                + "MemAvailable:    1024000 kB\n"
                + "#################################\n"
                + "Partitions and disk usage:\n"
                + "#################################\n"
                + "Filesystem      Size  Used Avail Use% Mounted on\n"
                + "/dev/root        14G  5.0G  9.0G  36% /\n"
                + "/dev/mmcblk0p1  100M   10M   90M  10% /boot\n"
                + "Timezone:\n"
                + "Europe/Berlin\n"
                + "#################################\n"
                + "Network status:\n"
                + "#################################\n"
                + "Network state: {\"automatic\":true,\"dhcp\":true}\n"
                + "ifconfig eth0:\n"
                + "eth0      Link encap:Ethernet  HWaddr " + MAC1 + "\n"
                + "          inet addr:" + LAN_HOST_IP + "  Bcast:10.77.88.255  Mask:255.255.255.0\n"
                + "          inet6 addr: " + IP6_1 + "/64 Scope:Global\n"
                + "          inet6 addr: fe80::1%eth0 Scope:Link\n"
                + "          UP BROADCAST RUNNING MULTICAST  MTU:1500\n"
                + "ip a:\n"
                + "2: eth0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 state UP\n"
                + "    link/ether " + MAC1_DASH + " brd ff:ff:ff:ff:ff:ff\n"
                + "    inet " + LAN_HOST_IP + "/24 scope global eth0\n"
                + "    inet6 " + IP6_FULL + "/64 scope global\n"
                + "    inet6 " + IP6_UP + "/64 scope global\n"
                + "    inet6 " + IP6_MAPPED + "/128 scope global\n"
                + "    inet6 " + IP6_NAT64 + "/96 scope global\n"
                + "#################################\n"
                + "ip route show:\n"
                + "default via " + GATEWAY + " dev eth0\n"
                + "10.77.88.0/24 dev eth0 proto kernel scope link src " + LAN_HOST_IP + "\n"
                + "#################################\n"
                + "ip -6 route show:\n"
                + "default via fe80::1 dev eth0\n"
                + "2001:db8:102:304::/64 dev eth0 proto kernel\n"
                + "#################################\n"
                + "Last DHCP event:\n"
                + "{\"ip\":\"" + IP1 + "\",\"mac\":\"" + MAC1_DOTTED + "\",\"hostname\":\"" + HOST1 + "\"}\n"
                + "#################################\n"
                + "Gateway: " + GATEWAY + "\n"
                + "#################################\n"
                + "DNS-Server: # Generated by resolvconf\n"
                + "nameserver " + DNS1 + "\n"
                + "search " + HOST_SEARCH + " example.org\n"
                + "#################################\n"
                + "Traceroute to my.eblocker.org:\n"
                + " 1  " + GATEWAY + "  0.5 ms\n"
                + " 2  " + IP3 + "  1.5 ms\n"
                + "#################################\n"
                + "Network configuration:\n"
                + "{\"automatic\":true,\"dhcp\":true,\"ip\":\"" + LAN_HOST_IP + "\"}\n"
                + "Network IPv6 configuration:\n"
                + "{\"ip6\":\"" + IP6_1 + "\",\"enabled\":true}\n"
                + "#################################\n"
                + "Updates: \n"
                + "#################################\n"
                + "Installed eBlockerOS version: {\"version\":\"4.6.14\",\"name\":\"eBlockerOS\"}\n"
                + "#################################\n"
                + "Registration status: \n"
                + "{\"registrationState\":\"REGISTERED\",\"deviceId\":\"" + DEVID + "\","
                + "\"deviceName\":\"" + DEVICE1 + "\",\"deviceRegisteredBy\":\"" + REGISTRAR + "\","
                + "\"licenseType\":\"LIFETIME\",\"localMode\":false,"
                + "\"productInfo\":{\"productName\":\"eBlocker\"}}\n"
                + "#################################\n"
                + "TLS: \n"
                + "#################################\n"
                + "TLS support enabled: true\n"
                + "#################################\n"
                + "Anonymization settings:\n"
                + "#################################\n"
                + "WebRTC blocking enabled: true\n"
                + "Do Not Track setting: false\n"
                + "#################################\n"
                + "eblocker-device.properties:\n"
                + "registrationState=REGISTERED\n"
                + "registrationCpuSerial=" + SERIAL + "\n"
                + "deviceId=" + DEVID + "\n"
                + "deviceName=" + DEVICE1 + "\n"
                + "deviceRegisteredBy=" + REGISTRAR + "\n"
                + "licenseType=LIFETIME\n"
                + "deviceCredentials=EBMARK-DEVICE-CREDENTIAL\n"
                + "licenseCredentials=EBMARK-LICENSE-CREDENTIAL\n"
                + "architecture=arm64\n"
                + "wifi=true\n"
                + "#################################\n"
                + "OpenVPN server directory (/etc/openvpn):\n"
                + "/etc/openvpn/:\n"
                + "total 8\n"
                + "-rw------- 1 root root 1234 Dec 31 12:00 " + FILE1 + "\n"
                + "-rw------- 1 root root  512 Dec 31 12:00 " + FILE2 + "\n"
                + "#################################\n"
                + "Squid status:\n"
                + "● squid.service - Squid Web Proxy\n"
                + "     Active: active (running)\n"
                + "#################################\n"
                + "password=EBMARK-PASSWORD-9f3a\n"
                + "Authorization: Bearer EBMARK-BEARER-TOKEN\n"
                + "jwt: eyJhbGciOiJIUzI1NiJ9.EBMARKJWT.c2lnbmF0dXJl\n"
                + "-----BEGIN RSA PRIVATE KEY-----\n"
                + "EBMARK-PRIVATE-KEY-MATERIAL\n"
                + "-----END RSA PRIVATE KEY-----\n"
                + "-----BEGIN OpenVPN Static key V1-----\n"
                + "EBMARK-STATIC-KEY-MATERIAL\n"
                + "-----END OpenVPN Static key V1-----\n"
                + "system token: " + SYSTEM_TOKEN + "\n"
                + "extra line with mac " + BSSID + " and bssid " + BSSID + " and mac " + MAC1_DOTTED + "\n";
    }

    private static String richJournal() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 650; i++) {
            if (i == 0) {
                builder.append("Dec 31 host ERROR early ").append(DEVICE1).append(' ').append(HOST_TARGET).append('\n');
            } else if (i == 20) {
                builder.append("Dec 31 host INFO old token=EBMARK-JOURNAL-TOKEN\n");
            } else if (i == 300) {
                builder.append("Dec 31 host INFO password=EBMARK-PASSWORD-XYZ\n");
            } else if (i == 640) {
                builder.append("Dec 31 host INFO pii ").append(IP1).append(' ').append(IP2).append(' ').append(IP3)
                        .append(' ').append(IPV6_PLACEHOLDER_FULL).append(' ').append(IPV6_PLACEHOLDER_UP)
                        .append(' ').append(IP6_1)
                        .append("\n");
            } else if (i == 641) {
                builder.append("Dec 31 host INFO pii [").append(IP6_1).append("]:443 ").append("fe80::1%eth0 ")
                        .append(IP6_MAPPED).append(' ').append(IP6_NAT64).append(' ').append(IP6_1).append("/64\n");
            } else if (i == 642) {
                builder.append("Dec 31 host INFO mac ").append(MAC1).append(' ').append(MAC1_DASH).append(' ')
                        .append(MAC1_DOTTED).append(' ').append(MAC2).append(' ').append("BSSID=").append(BSSID)
                        .append(" SSID='").append(SSID).append("'\n");
            } else if (i == 643) {
                builder.append("Dec 31 host INFO net ").append(URL).append(' ').append(EMAIL).append(' ')
                        .append(HOST_TARGET).append(' ').append(HOST_SEARCH).append(' ').append(SOURCE_HOST).append('\n');
            } else if (i == 644) {
                builder.append("Dec 31 host INFO user ").append(USER1).append(" for user ").append(USER1)
                        .append(" USER=").append(USER1).append(" /home/").append(USER1).append("\n");
            } else if (i == 645) {
                builder.append("Dec 31 host INFO pii ").append(DEVICE1).append(' ').append(DEVICE2).append(' ')
                        .append(HOST1).append(' ').append(LIST).append(' ').append(RESOLVER).append(' ')
                        .append("serial=").append(SERIAL).append(" deviceId=").append(DEVID).append("\n");
            } else if (i == 646) {
                builder.append("Dec 31 host INFO secrets Authorization: Bearer EBMARK-BEARER-TOKEN jwt "
                        + "eyJhbGciOiJIUzI1NiJ9.EBMARKJWT.c2lnbmF0dXJl psk=EBMARK-PSK-7\n");
            } else if (i == 647) {
                builder.append("Dec 31 host openvpn /etc/openvpn/").append(FILE1).append(" CN=").append(USER1)
                        .append(" from ").append(IP1).append("\n");
            } else if (i == 648) {
                builder.append("Dec 31 host INFO dhcp client-hostname \"").append(HOST1).append("\" uid \"")
                        .append(DHCP_UID).append("\"\n");
            } else if (i == 649) {
                builder.append("Dec 31 host INFO apt ").append(URL).append(' ').append(IP3)
                        .append(" for user ").append(USER2).append("\n");
            } else {
                builder.append("Dec 31 host INFO filler line ").append(i).append('\n');
            }
        }
        return builder.toString();
    }

    private static final String IPV6_PLACEHOLDER_FULL = IP6_FULL;
    private static final String IPV6_PLACEHOLDER_UP = IP6_UP;

    private static String richSystemLog() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 650; i++) {
            if (i == 0) {
                builder.append("2026-12-31 ERROR early system ").append(DEVICE1).append(' ').append(IP1).append('\n');
            } else if (i == 5) {
                builder.append("2026-12-31 WARN warn system ").append(HOST_TARGET).append('\n');
            } else if (i == 300) {
                builder.append("2026-12-31 INFO password=EBMARK-PASSWORD-XYZ\n");
            } else if (i == 640) {
                builder.append("2026-12-31 INFO system pii ").append(USER1).append(' ').append(URL).append(' ')
                        .append(IP2).append(' ').append(IP6_1).append('\n');
            } else {
                builder.append("2026-12-31 INFO filler system line ").append(i).append('\n');
            }
        }
        return builder.toString();
    }

    // ---- helpers ----

    private static DiagnosticsReportBuilder.BuiltReport build(DiagnosticsProfile profile,
                                                              List<DiagnosticsReportBuilder.RawEntry> fixture,
                                                              String clientIp) throws IOException {
        return DiagnosticsReportBuilder.build(profile, "report-" + profile.name(),
                "2026-12-31T12:00:00Z", SYSTEM_TOKEN, fixture, clientIp);
    }

    private static String text(byte[] bytes) {
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static String tokenIn(String text, String token) {
        assertTrue(text.contains(token), "token " + token + " not found in " + text);
        return token;
    }

    private static SectionStatus section(DiagnosticsReportBuilder.BuiltReport report, String entryPath) {
        return report.getManifest().getSections().stream()
                .filter(s -> entryPath.equals(s.getEntryPath()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing section " + entryPath));
    }

    private static void assertStatus(DiagnosticsReportBuilder.BuiltReport report, String relativePath,
                                     SectionStatus.Status expected) {
        String entryPath = DiagnosticsReportService.PREFIX + relativePath;
        assertEquals(expected, section(report, entryPath).getStatus(), entryPath);
    }

    private static void assertReason(DiagnosticsReportBuilder.BuiltReport report, String entryPath, String expected) {
        WithheldEntry entry = report.getManifest().getWithheld().stream()
                .filter(w -> entryPath.equals(w.getEntryPath()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing withheld entry " + entryPath));
        assertEquals(expected, entry.getReason(), entryPath);
    }

    private static void assertPreviewSafe(DiagnosticsReportBuilder.BuiltReport report, String... forbidden) {
        assertTrue(report.getSnippets().size() >= 3 && report.getSnippets().size() <= 6,
                "snippet count " + report.getSnippets().size());
        for (PreviewSnippet snippet : report.getSnippets()) {
            String content = snippet.getContent();
            long lines = content.isEmpty() ? 0 : content.split("\n", -1).length;
            assertTrue(lines <= 20, snippet.getId() + " lines " + lines);
            assertTrue(content.getBytes(StandardCharsets.UTF_8).length <= 2048, snippet.getId() + " bytes");
            for (String value : forbidden) {
                assertFalse(content.contains(value), snippet.getId() + " leaked " + value);
            }
        }
        String json = new String(JsonHttpSerializer.standard().serialize(report.getManifest()),
                StandardCharsets.UTF_8);
        for (String value : forbidden) {
            assertFalse(json.contains(value), "manifest leaked " + value);
        }
        for (String warning : report.getWarnings()) {
            for (String value : forbidden) {
                assertFalse(warning.contains(value), "warnings leaked " + value);
            }
        }
    }

    private static String previewText(DiagnosticsReportBuilder.BuiltReport report) {
        PreviewResponse preview = new PreviewResponse("job-1", report.getManifest().getProfile(),
                DiagnosticsJobState.FINISHED, report.getZipBytes().length, report.getFileCount(),
                report.getManifest(), report.getSnippets(), report.getWarnings());
        return new String(JsonHttpSerializer.standard().serialize(preview), StandardCharsets.UTF_8);
    }

    private static void assertNoMarkerInZipBytes(byte[] zipBytes, String marker) {
        String latin1 = new String(zipBytes, StandardCharsets.ISO_8859_1);
        assertFalse(latin1.contains(marker), "raw zip bytes contain " + marker);
    }

    private static String[] concat(String[] a, String[] b) {
        String[] result = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }

    private static void assertNoForbidden(Map<String, byte[]> entries, String[] forbidden) {
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String utf8 = new String(entry.getValue(), StandardCharsets.UTF_8);
            String latin1 = new String(entry.getValue(), StandardCharsets.ISO_8859_1);
            for (String value : forbidden) {
                assertFalse(utf8.contains(value) || latin1.contains(value),
                        entry.getKey() + " leaked " + value);
            }
        }
    }

    private static void assertNoMarkers(Map<String, byte[]> entries, String marker) {
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String utf8 = new String(entry.getValue(), StandardCharsets.UTF_8);
            String latin1 = new String(entry.getValue(), StandardCharsets.ISO_8859_1);
            assertFalse(utf8.contains(marker) || latin1.contains(marker), entry.getKey() + " contains " + marker);
        }
    }

    private static Map<String, byte[]> readZip(byte[] report) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Path zipFile = Files.createTempFile("p2-check", ".zip");
        try {
            Files.write(zipFile, report);
            try (ZipFile zip = new ZipFile(zipFile.toFile(), StandardCharsets.UTF_8)) {
                Enumeration<? extends ZipEntry> enumeration = zip.entries();
                while (enumeration.hasMoreElements()) {
                    ZipEntry entry = enumeration.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    try (java.io.InputStream in = zip.getInputStream(entry)) {
                        byte[] data = in.readAllBytes();
                        CRC32 crc = new CRC32();
                        crc.update(data);
                        assertEquals(entry.getCrc(), crc.getValue(), "CRC mismatch for " + entry.getName());
                        entries.put(entry.getName(), data);
                    }
                }
            }
        } finally {
            Files.deleteIfExists(zipFile);
        }
        return entries;
    }
}
