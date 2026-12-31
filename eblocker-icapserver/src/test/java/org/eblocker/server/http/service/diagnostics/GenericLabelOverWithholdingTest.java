package org.eblocker.server.http.service.diagnostics;

import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GenericLabelOverWithholdingTest {
    private static final String TOKEN = "---SYSTEM-TOKEN---";
    private static final String OS_HOSTNAME = "fixture-os-host";

    @Test
    void realisticSupportSectionsAreRedactedNotWithheldForGenericSubstrings() throws IOException {
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(entry("devices.json", "[{\"id\":\"EBMARK-DEV-001\",\"name\":\"EBMARK-Device-1\","
                + "\"vendor\":\"ServerWorks\",\"enabled\":true,\"paused\":false,\"isOnline\":true,"
                + "\"nameSource\":\"DHCP\",\"hardwareAddress\":\"02:1a:2b:3c:4d:5e\","
                + "\"ipAddresses\":[\"203.0.113.17\"],\"assignedUser\":\"EBMARK-User-1\","
                + "\"serial\":\"EBMARK-SERIAL-001\"}]"));
        fixture.add(entry("dns-settings.json", "{\"defaultResolver\":\"dhcp\","
                + "\"resolverConfigs\":{\"dhcp\":{\"nameServers\":[{\"protocol\":\"UDP\","
                + "\"address\":\"10.77.88.53\",\"port\":53}]},\"tor\":{\"nameServers\":[]},"
                + "\"EBMARK-Resolver\":{\"nameServers\":[{\"protocol\":\"UDP\",\"address\":\"10.77.88.54\","
                + "\"port\":53}]}},\"localDnsRecords\":[{\"builtin\":false,\"hidden\":false,"
                + "\"name\":\"EBMARK-target.example\",\"ipAddress\":\"203.0.113.17\"}],"
                + "\"localDnsZones\":[],\"filteredPeers\":[\"device:021a2b3c4d5e\"]}"));
        fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\n"
                + "Gateway: 10.77.88.1\nnameserver 10.77.88.53\nsearch EBMARK-dns-search.example\n"
                + "server status nameservers monitor factor torrent dhcp tor client server\n"
                + "OpenVPN server directory (/etc/openvpn):\n"
                + "/etc/openvpn/:\n"
                + "/etc/openvpn/client/:\n"
                + "/etc/openvpn/server/:\n"
                + "-rw------- 1 root root 1234 Dec 31 12:00 EBMARK-client-1.ovpn\n"
                + "#################################\n"));
        fixture.add(entry("tasks-log.json", "{\"EBMARK-Task-1\":[{\"success\":true,"
                + "\"error\":\"monitor factor torrent nameservers dhcp tor client server\",\"startTime\":1}]}"));
        fixture.add(entry("tasks-stats.json", "{\"EBMARK-Task-1\":{\"success\":true,\"duration\":5,"
                + "\"note\":\"nameservers monitor factor torrent\"}}"));
        fixture.add(entry("events.log", "[2026-12-31T12:00:00Z] DEVICE_FOUND {deviceName=EBMARK-Device-1, "
                + "note=monitor factor torrent nameservers dhcp tor client server}\n"));
        fixture.add(entry("journal_catalog.log",
                "Dec 31 12:00:00 fixture-os-host systemd[1]: nameservers monitor factor torrent "
                        + "dhcp tor client server\n"
                        + "Dec 31 12:00:01 fixture-os-host openvpn[1]: file /etc/openvpn/client/fixture.conf\n"
                        + "Dec 31 12:00:02 fixture-os-host squid[2]: EBMARK-target.example\n"));
        fixture.add(entry("eblocker-system.log",
                "2026-12-31 INFO nameservers monitor factor torrent dhcp tor client server\n"
                        + "2026-12-31 WARN EBMARK-target.example 203.0.113.17\n"));
        fixture.add(entry("filter-service-warnings.log",
                "Dec 31 12:00:00 warn nameservers monitor factor torrent dhcp tor client server\n"));
        fixture.add(entry("filter-runtime-status.txt",
                "UTC: 2026-12-31T12:00:00Z\nnameservers monitor factor torrent dhcp tor client server\n"));
        fixture.add(entry("certificate-validator.log",
                "Dec 31 12:00:00 certvalidator: nameservers monitor factor torrent\n"));
        fixture.add(entry("install-eblocker-updates.log",
                "update nameservers monitor factor torrent dhcp tor client server\n"));
        fixture.add(entry("apt/history.log",
                "Start-Date: 2026-12-31 nameservers monitor factor torrent dhcp tor client server\n"));
        fixture.add(entry("apt/term.log", "Terminal nameservers monitor factor torrent\n"));
        fixture.add(entry("network-packet-info.log", "Ip:\n    1 total packets received\n"));
        fixture.add(entry("netty-pool.txt", "heap arena(s): 1\n"));

        DiagnosticsReportBuilder.BuiltReport report = build(fixture);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        long verificationFailed = report.getManifest().getWithheld().stream()
                .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason()))
                .count();
        assertEquals(0, verificationFailed, "unexpected verification_failed: "
                + report.getManifest().getWithheld());
        for (String path : new String[]{"devices.json", "dns-settings.json", "eblocker-status.log",
                "tasks-log.json", "tasks-stats.json", "events.log", "journal_catalog.log",
                "eblocker-system.log", "filter-service-warnings.log", "filter-runtime-status.txt",
                "certificate-validator.log", "install-eblocker-updates.log", "apt/history.log",
                "apt/term.log"}) {
            String entryPath = DiagnosticsReportService.PREFIX + path;
            assertTrue(entries.containsKey(entryPath), path + " must not be withheld");
            SectionStatus status = report.getManifest().getSections().stream()
                    .filter(s -> entryPath.equals(s.getEntryPath())).findFirst().orElseThrow();
            assertTrue(status.getStatus() == SectionStatus.Status.REDACTED
                            || status.getStatus() == SectionStatus.Status.INCLUDED,
                    path + " status " + status.getStatus());
        }
        String devices = text(entries.get(DiagnosticsReportService.PREFIX + "devices.json"));
        assertTrue(devices.contains("ServerWorks"), devices);
        assertFalse(devices.contains("EBMARK-Device-1"), devices);
        String dns = text(entries.get(DiagnosticsReportService.PREFIX + "dns-settings.json"));
        assertTrue(dns.contains("nameServers"), dns);
        assertFalse(dns.contains("EBMARK-Resolver"), dns);
        String tasks = text(entries.get(DiagnosticsReportService.PREFIX + "tasks-log.json"));
        assertTrue(tasks.contains("nameservers"), tasks);
        assertTrue(tasks.contains("monitor"), tasks);
        assertTrue(tasks.contains("torrent"), tasks);
        String journal = text(entries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        assertTrue(journal.contains("nameservers"), journal);
        assertTrue(journal.contains("monitor"), journal);
        assertTrue(journal.contains("factor"), journal);
        assertTrue(journal.contains("torrent"), journal);
        assertFalse(journal.contains("EBMARK-target.example"), journal);
        // Generic OpenVPN directory labels are not registered as identifying file values;
        // the real identifying file name is still tokenized.
        assertTrue(journal.contains("file-"), journal);
        assertFalse(journal.contains("EBMARK-client-1.ovpn"), journal);
        String status = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        assertTrue(status.contains("client server"), status);
        assertTrue(report.getManifest().getRedactionCounts().get("file") >= 1);
        assertFalse(previewText(report).contains("EBMARK-"));
    }

    @Test
    void builtInResolverTransportProtocolAndCustomListLabelsDoNotWithhold() throws IOException {
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(entry("devices.json", "[{\"id\":\"EBMARK-DEV-001\",\"name\":\"EBMARK-Device-1\","
                + "\"vendor\":\"CUSTOM\",\"enabled\":true,\"paused\":false,"
                + "\"hardwareAddress\":\"02:1a:2b:3c:4d:5e\",\"ipAddresses\":[\"203.0.113.17\"],"
                + "\"assignedUser\":\"EBMARK-User-1\"}]"));
        fixture.add(entry("dns-settings.json", "{\"defaultResolver\":\"doh\","
                + "\"secureDns\":{\"transport\":\"DOH\",\"plainMode\":\"random\","
                + "\"dotMode\":\"round_robin\",\"dohMode\":\"default\",\"provider\":\"cloudflare\","
                + "\"dohServers\":[\"203.0.113.53\"]},"
                + "\"resolverConfigs\":{"
                + "\"custom\":{\"nameServers\":[{\"protocol\":\"UDP\",\"address\":\"10.77.88.53\",\"port\":53}]},"
                + "\"doh\":{\"nameServers\":[{\"protocol\":\"DOH\",\"address\":\"203.0.113.53\",\"port\":443}]},"
                + "\"secure\":{\"nameServers\":[{\"protocol\":\"DOT\",\"address\":\"203.0.113.54\",\"port\":853}]},"
                + "\"dot\":{\"nameServers\":[{\"protocol\":\"DOT\",\"address\":\"203.0.113.55\",\"port\":853}]},"
                + "\"plain\":{\"nameServers\":[{\"protocol\":\"TCP\",\"address\":\"203.0.113.56\",\"port\":53}]},"
                + "\"tcp\":{\"nameServers\":[{\"protocol\":\"TCP\",\"address\":\"203.0.113.57\",\"port\":53}]},"
                + "\"udp\":{\"nameServers\":[{\"protocol\":\"UDP\",\"address\":\"203.0.113.58\",\"port\":53}]},"
                + "\"round_robin\":{\"nameServers\":[]},\"random\":{\"nameServers\":[]},"
                + "\"EBMARK-Resolver\":{\"nameServers\":[]}},"
                + "\"resolverConfigNameByIp\":{\"203.0.113.53\":\"doh\"},\"localDnsRecords\":[],\"localDnsZones\":[]}"));
        fixture.add(entry("dns-state.json", "{\"enabled\":true,\"resolverByDeviceId\":"
                + "{\"EBMARK-DEV-001\":\"custom\"}}"));
        fixture.add(entry("custom-list-diagnostics.tsv",
                "id\tname\ttype\tcategory\tformat\tenabled\tupdate_status\tupdate_error\tsource_host\t"
                        + "bytes\tlines\tblank_lines\tcandidate_rules\tsampled_rules\trecognized_sampled_rules\t"
                        + "wildcard_only_lines\tfinding\tinspection_error\n"
                        + "1013\tEBMARK-List-Name\tPATTERN\tCUSTOM\tEASYLIST\ttrue\tREADY\t"
                        + "update failed for EBMARK-target.example\tEBMARK-list-source.example\t10\t5\t1\t3\t"
                        + "0\t0\t1\tUNIVERSAL_RULE\t\n"));
        fixture.add(entry("journal_catalog.log", "Dec 31 12:00:00 fixture-os-host systemd[1]: "
                + "custom secure dot doh doh3 dns-over-tls dns-over-https plain tcp udp round_robin random "
                + "cloudflare quad9 nameservers monitor factor torrent\n"));
        fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\nGateway: 10.77.88.1\n"
                + "nameserver 10.77.88.53\nsearch EBMARK-dns-search.example\n"));

        DiagnosticsReportBuilder.BuiltReport report = build(fixture);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        assertEquals(0, report.getManifest().getWithheld().stream()
                        .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason())).count(),
                "built-in generic labels must not withhold: " + report.getManifest().getWithheld());
        for (String path : new String[]{"devices.json", "dns-settings.json", "dns-state.json",
                "custom-list-diagnostics.tsv", "journal_catalog.log", "eblocker-status.log"}) {
            String entryPath = DiagnosticsReportService.PREFIX + path;
            assertTrue(entries.containsKey(entryPath), path + " must not be withheld: "
                    + report.getManifest().getWithheld());
            SectionStatus status = report.getManifest().getSections().stream()
                    .filter(s -> entryPath.equals(s.getEntryPath())).findFirst().orElseThrow();
            assertTrue(status.getStatus() == SectionStatus.Status.REDACTED
                            || status.getStatus() == SectionStatus.Status.INCLUDED,
                    path + " status " + status.getStatus());
        }
        String devices = text(entries.get(DiagnosticsReportService.PREFIX + "devices.json"));
        assertTrue(devices.contains("\"vendor\":\"CUSTOM\""), devices);
        assertFalse(devices.contains("EBMARK-"), devices);
        String dns = text(entries.get(DiagnosticsReportService.PREFIX + "dns-settings.json"));
        assertTrue(dns.contains("\"transport\":\"DOH\""), dns);
        assertTrue(dns.contains("\"plainMode\":\"random\""), dns);
        assertTrue(dns.contains("\"dotMode\":\"round_robin\""), dns);
        assertTrue(dns.contains("\"dohMode\":\"default\""), dns);
        assertTrue(dns.contains("\"protocol\":\"DOH\""), dns);
        assertTrue(dns.contains("\"protocol\":\"DOT\""), dns);
        assertTrue(dns.contains("\"protocol\":\"UDP\""), dns);
        assertTrue(dns.contains("\"protocol\":\"TCP\""), dns);
        assertTrue(dns.contains("\"defaultResolver\":\"resolver-"), dns);
        assertTrue(dns.contains("\"provider\":\"host-"), dns);
        assertFalse(dns.contains("EBMARK-"), dns);
        String tsv = text(entries.get(DiagnosticsReportService.PREFIX + "custom-list-diagnostics.tsv"));
        assertTrue(tsv.contains("\tCUSTOM\t"), tsv);
        assertTrue(tsv.contains("\tUNIVERSAL_RULE\t"), tsv);
        assertTrue(tsv.contains("\tlist-"), tsv);
        assertFalse(tsv.contains("EBMARK-"), tsv);
        String journal = text(entries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        assertTrue(journal.contains("custom secure dot doh doh3 dns-over-tls dns-over-https plain tcp udp "
                + "round_robin random"), journal);
        assertTrue(journal.contains("quad9 nameservers monitor factor torrent"), journal);
        String status = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        assertTrue(Pattern.compile("nameserver (?:dns|net)-\\d+(?:-host-\\d+)?").matcher(status).find(),
                status);
        assertFalse(status.contains("EBMARK-"), status);
        assertFalse(previewText(report).contains("EBMARK-"));
    }

    @Test
    void builtInLabelsAsRealIdentitiesAreStillRedactedAndVerified() {
        String[] labels = {"custom", "secure", "dot", "doh", "plain", "tcp", "udp", "round_robin",
                "random", "doh3", "dns-over-tls", "dns-over-https", "cloudflare", "quad9"};
        RedactionContext.Category[] categories = {
                RedactionContext.Category.DEVICE, RedactionContext.Category.USER,
                RedactionContext.Category.HOST, RedactionContext.Category.SSID,
                RedactionContext.Category.LIST};
        for (String label : labels) {
            for (RedactionContext.Category category : categories) {
                RedactionContext ctx = new RedactionContext();
                // Generic FILE/RESOLVER labels are skipped...
                assertNotNull(ctx.tokenFor(RedactionContext.Category.FILE, label));
                assertNotNull(ctx.tokenFor(RedactionContext.Category.RESOLVER, label));
                Set<String> generic = ctx.verifiableKnownValues().stream()
                        .map(v -> v.getRaw().toLowerCase(java.util.Locale.ROOT))
                        .collect(Collectors.toSet());
                assertFalse(generic.contains(label), label + " generic must not verify: " + generic);
                // ...but a real identity with the same value is redacted and verified.
                String token = ctx.tokenFor(category, label);
                assertNotNull(token, label + "/" + category);
                Set<String> active = ctx.verifiableKnownValues().stream()
                        .map(v -> v.getRaw().toLowerCase(java.util.Locale.ROOT))
                        .collect(Collectors.toSet());
                assertTrue(active.contains(label), label + "/" + category + " must verify: " + active);
                String redacted = new FreeTextRedactor(ctx).redact(label + ": value (" + label + ").");
                Pattern standalone = Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(label)
                        + "(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE);
                assertFalse(standalone.matcher(redacted).find(),
                        label + "/" + category + " leaked in " + redacted);
                assertFalse(RedactionVerifier.check("journal_catalog.log",
                        (label + ": value").getBytes(StandardCharsets.UTF_8), DiagnosticsProfile.SUPPORT,
                        ctx, TOKEN, true).isClean(), label + "/" + category + " unredacted must fail");
                assertTrue(IndependentResidualScanner.scan("x" + label + "y", "journal_catalog.log",
                        ctx, true).isEmpty(), label + "/" + category + " alphanumeric concatenation");
            }
        }
    }

    @Test
    void discoverySkipsGenericDirectoryAndResolverLabelsButKeepsRealIdentities() {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("eblocker-status.log", ("Created by: 192.0.2.250\n"
                + "OpenVPN server directory (/etc/openvpn):\n"
                + "/etc/openvpn/:\n"
                + "/etc/openvpn/client/:\n"
                + "/etc/openvpn/server/:\n"
                + "-rw------- 1 root root 1234 Dec 31 12:00 EBMARK-client-1.ovpn\n"
                + "#################################\n").getBytes(StandardCharsets.UTF_8));
        entries.put("dns-settings.json", ("{\"defaultResolver\":\"doh\","
                + "\"resolverConfigs\":{\"dhcp\":{},\"tor\":{},\"custom\":{},\"secure\":{},"
                + "\"dot\":{},\"doh\":{},\"plain\":{},\"tcp\":{},\"udp\":{},\"round_robin\":{},"
                + "\"random\":{},\"EBMARK-Resolver\":{}},"
                + "\"resolverConfigNameByIp\":{\"10.77.88.53\":\"tor\",\"10.77.88.54\":\"custom\"}}")
                .getBytes(StandardCharsets.UTF_8));
        entries.put("dns-state.json", ("{\"enabled\":true,\"resolverByDeviceId\":"
                + "{\"EBMARK-DEV-001\":\"secure\"}}").getBytes(StandardCharsets.UTF_8));
        entries.put("devices.json", ("[{\"id\":\"EBMARK-DEV-001\",\"name\":\"guest\","
                + "\"assignedUser\":\"admin\"}]").getBytes(StandardCharsets.UTF_8));

        RedactionContext context = new RedactionContext();
        RedactionDiscovery.discover(entries, "192.0.2.250", OS_HOSTNAME, context);
        Set<String> verifiable = context.verifiableKnownValues().stream()
                .map(v -> v.getRaw().toLowerCase(java.util.Locale.ROOT))
                .collect(Collectors.toSet());
        for (String generic : new String[]{"client", "server", "dhcp", "tor", "custom", "secure",
                "dot", "doh", "plain", "tcp", "udp", "round_robin", "random"}) {
            assertFalse(verifiable.contains(generic), generic + " must not be a known identity: " + verifiable);
        }
        assertTrue(verifiable.contains("ebmark-client-1.ovpn"), verifiable.toString());
        assertTrue(verifiable.contains("ebmark-resolver"), verifiable.toString());
        // Real discovered generic device/user identities remain known and are redacted/verified.
        assertTrue(verifiable.contains("guest"), verifiable.toString());
        assertTrue(verifiable.contains("admin"), verifiable.toString());

        // Even if structured redaction allocates tokens for generic FILE/RESOLVER labels,
        // they must not become known-text replace/verify values.
        RedactionContext structured = new RedactionContext();
        assertNotNull(structured.tokenFor(RedactionContext.Category.FILE, "client"));
        assertNotNull(structured.tokenFor(RedactionContext.Category.FILE, "server"));
        assertNotNull(structured.tokenFor(RedactionContext.Category.RESOLVER, "dhcp"));
        assertNotNull(structured.tokenFor(RedactionContext.Category.RESOLVER, "tor"));
        Set<String> structuredVerifiable = structured.verifiableKnownValues().stream()
                .map(v -> v.getRaw().toLowerCase(java.util.Locale.ROOT))
                .collect(Collectors.toSet());
        assertFalse(structuredVerifiable.contains("client"), structuredVerifiable.toString());
        assertFalse(structuredVerifiable.contains("server"), structuredVerifiable.toString());
        assertFalse(structuredVerifiable.contains("dhcp"), structuredVerifiable.toString());
        assertFalse(structuredVerifiable.contains("tor"), structuredVerifiable.toString());
        for (String generic : new String[]{"custom", "secure", "dot", "doh", "plain", "tcp", "udp",
                "round_robin", "random", "doh3", "dns-over-tls", "dns-over-https", "cloudflare", "quad9"}) {
            assertNotNull(structured.tokenFor(RedactionContext.Category.RESOLVER, generic));
            assertNotNull(structured.tokenFor(RedactionContext.Category.FILE, generic));
        }
        structuredVerifiable = structured.verifiableKnownValues().stream()
                .map(v -> v.getRaw().toLowerCase(java.util.Locale.ROOT))
                .collect(Collectors.toSet());
        for (String generic : new String[]{"custom", "secure", "dot", "doh", "plain", "tcp", "udp",
                "round_robin", "random", "doh3", "dns-over-tls", "dns-over-https", "cloudflare", "quad9"}) {
            assertFalse(structuredVerifiable.contains(generic),
                    generic + " generic must not verify: " + structuredVerifiable);
        }
        assertTrue(IndependentResidualScanner.scan("nameservers monitor factor torrent",
                "journal_catalog.log", structured, true).isEmpty());

        // A real identity discovered after a skipped generic label (e.g. a device
        // actually named "client") must be upgraded to active replacement/verification.
        String deviceToken = structured.tokenFor(RedactionContext.Category.DEVICE, "client");
        assertTrue(deviceToken.startsWith("device-"), deviceToken);
        Set<String> upgraded = structured.verifiableKnownValues().stream()
                .map(v -> v.getRaw().toLowerCase(java.util.Locale.ROOT))
                .collect(Collectors.toSet());
        assertTrue(upgraded.contains("client"), upgraded.toString());
        assertEquals("x says device-1:", new FreeTextRedactor(structured).redact("x says client:"));

        // True leaks with real short/generic identities and punctuation are still caught.
        Set<String> leaks = IndependentResidualScanner.scan("guest: hello admin. and guest_x",
                "journal_catalog.log", context, true);
        assertTrue(leaks.contains("known_value"), leaks.toString());
        // An unredacted OS hostname is still a known_value residual.
        RedactionVerifier.Result hostLeak = RedactionVerifier.check("journal_catalog.log",
                (OS_HOSTNAME + ": started").getBytes(StandardCharsets.UTF_8), DiagnosticsProfile.SUPPORT,
                context, TOKEN, true);
        assertFalse(hostLeak.isClean());
        assertTrue(hostLeak.getCategories().contains("known_value"), hostLeak.getCategories().toString());
        assertFalse(RedactionVerifier.check("journal_catalog.log",
                "guest: hello admin.".getBytes(StandardCharsets.UTF_8), DiagnosticsProfile.SUPPORT,
                context, TOKEN, true).isClean());
        // Ordinary words containing those names as substrings do not trigger false failures.
        assertTrue(IndependentResidualScanner.scan("guestbook adminPanel guests administrators",
                "journal_catalog.log", context, true).isEmpty());
        FreeTextRedactor redactor = new FreeTextRedactor(context);
        String output = redactor.redact("guest: admin. guestbook adminPanel");
        assertTrue(output.contains("host-") || output.contains("device-") || output.contains("user-"), output);
        assertFalse(Pattern.compile("(?<![A-Za-z0-9])guest(?![A-Za-z0-9])").matcher(output).find(), output);
        assertFalse(Pattern.compile("(?<![A-Za-z0-9])admin(?![A-Za-z0-9])").matcher(output).find(), output);
        assertTrue(output.contains("guestbook"), output);
        assertTrue(output.contains("adminPanel"), output);
    }

    private static DiagnosticsReportBuilder.RawEntry entry(String path, String content) {
        return new DiagnosticsReportBuilder.RawEntry(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static DiagnosticsReportBuilder.BuiltReport build(List<DiagnosticsReportBuilder.RawEntry> fixture)
            throws IOException {
        return DiagnosticsReportBuilder.build(DiagnosticsProfile.SUPPORT, "report-generic-test",
                "2026-12-31T12:00:00.123Z", TOKEN, fixture, "192.0.2.250", OS_HOSTNAME);
    }

    private static String previewText(DiagnosticsReportBuilder.BuiltReport report) {
        PreviewResponse preview = new PreviewResponse("job-1", DiagnosticsProfile.SUPPORT,
                DiagnosticsJobState.FINISHED, report.getZipBytes().length, report.getFileCount(),
                report.getManifest(), report.getSnippets(), report.getWarnings());
        return new String(JsonHttpSerializer.standard().serialize(preview), StandardCharsets.UTF_8);
    }

    private static String text(byte[] bytes) {
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> readZip(byte[] report) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Path zipFile = Files.createTempFile("generic-check", ".zip");
        try {
            Files.write(zipFile, report);
            try (ZipFile zip = new ZipFile(zipFile.toFile(), StandardCharsets.UTF_8)) {
                Enumeration<? extends ZipEntry> enumeration = zip.entries();
                while (enumeration.hasMoreElements()) {
                    ZipEntry entry = enumeration.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    try (InputStream in = zip.getInputStream(entry)) {
                        entries.put(entry.getName(), in.readAllBytes());
                    }
                }
            }
        } finally {
            Files.deleteIfExists(zipFile);
        }
        return entries;
    }
}
