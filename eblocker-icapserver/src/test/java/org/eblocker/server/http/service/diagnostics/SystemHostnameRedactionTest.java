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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SystemHostnameRedactionTest {
    private static final String TOKEN = "---SYSTEM-TOKEN---";

    @Test
    void systemHostnameSourceValidatesFilesSafely() throws IOException {
        Path dir = Files.createTempDirectory("hostname-test");
        try {
            Path file = dir.resolve("hostname");
            Files.writeString(file, "eblocker-test-vm\n", StandardCharsets.UTF_8);
            assertEquals("eblocker-test-vm", SystemHostname.read(file));
            Files.writeString(file, "\uFEFFfixture.example.\n", StandardCharsets.UTF_8);
            assertEquals("fixture.example", SystemHostname.read(file));
            Files.writeString(file, "  eblocker  \n\n", StandardCharsets.UTF_8);
            assertEquals("eblocker", SystemHostname.read(file));
            Files.writeString(file, "", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "  \n\t\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "my_host\n", StandardCharsets.UTF_8);
            assertEquals("my_host", SystemHostname.read(file));
            Files.writeString(file, "m\u00fcnchen\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "bad host name\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "bad/host\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "localhost\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "localhost.localdomain\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "localdomain\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "192.0.2.250\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "::1\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "x\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            Files.writeString(file, "a".repeat(254) + "\n", StandardCharsets.UTF_8);
            assertNull(SystemHostname.read(file));
            assertNull(SystemHostname.read(dir.resolve("missing")));
            assertNull(SystemHostname.read(null));

            // Fallback source (/proc/sys/kernel/hostname equivalent) when primary is absent/empty/invalid.
            Path primary = dir.resolve("missing-primary");
            Path fallback = dir.resolve("kernel-hostname");
            Files.writeString(fallback, "kernel-host\n", StandardCharsets.UTF_8);
            assertEquals("kernel-host", SystemHostname.readDefault(primary, fallback));
            Files.writeString(file, "", StandardCharsets.UTF_8);
            assertEquals("kernel-host", SystemHostname.readDefault(file, fallback));
            Files.writeString(file, "primary-host\n", StandardCharsets.UTF_8);
            assertEquals("primary-host", SystemHostname.readDefault(file, fallback));
            assertNull(SystemHostname.readDefault(dir.resolve("missing-primary"), dir.resolve("missing-fallback")));
            assertEquals("vmhost.example.test", SystemHostname.normalizeCandidate("vmhost.example.test"));
            assertEquals("vmhost", SystemHostname.shortName("vmhost.example.test"));
            assertNull(SystemHostname.shortName("singlelabel"));
        } finally {
            Files.deleteIfExists(dir.resolve("hostname"));
            Files.deleteIfExists(dir.resolve("kernel-hostname"));
            Files.deleteIfExists(dir);
        }
    }

    @Test
    void supportRedactsBareSyslogHostnameWithStrictBoundariesAndConsistentToken() throws IOException {
        String host = "eblocker-test-vm";
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(entry("devices.json", "[{\"id\":\"device:021a2b3c4d5e\",\"name\":\"EBMARK-Device-1\","
                + "\"enabled\":true,\"ipAddresses\":[\"203.0.113.17\"]}]"));
        fixture.add(entry("dns-service-errors.log", ""
                + "2026-12-31T12:00:00.123Z eblocker-test-vm eblocker-coredns[57132]: [ERROR] lookup EBMARK-target.example\n"
                + "2026-12-31T12:00:01.987654321Z eblocker-test-vm eblocker-coredns[57132]: [ERROR] timeout 203.0.113.17\n"
                + "Dec 31 12:00:02 eblocker-test-vm kernel: message\n"));
        fixture.add(entry("journal_catalog.log", ""
                + "Dec 31 12:00:03 eblocker-test-vm systemd[1]: Started eblocker-icap.service\n"
                + "Dec 31 12:00:04 eblocker-test-vm: colon message\n"
                + "Dec 31 12:00:05 host eblocker-test-vm, comma (eblocker-test-vm) end\n"
                + "Dec 31 12:00:06 eblocker-test-vm\n"
                + "Dec 31 12:00:07 my-eblocker-test-vm eblocker-test-vm_backup eblocker-test-vm2 xeblocker-test-vm stay\n"));
        fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\nGateway: 10.77.88.1\n"
                + "unit eblocker-icap.service running\n"));

        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, host);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        // No standalone hostname remains in any archive entry or generated metadata.
        Pattern standalone = Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(host) + "(?![A-Za-z0-9_-])");
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String text = new String(entry.getValue(), StandardCharsets.UTF_8);
            assertFalse(standalone.matcher(text).find(), entry.getKey() + " leaked hostname: " + text);
        }
        assertFalse(standalone.matcher(previewText(report, DiagnosticsProfile.SUPPORT)).find());
        // Substring words must not be corrupted.
        String journal = text(entries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        assertTrue(journal.contains("my-eblocker-test-vm"), journal);
        assertTrue(journal.contains("eblocker-test-vm_backup"), journal);
        assertTrue(journal.contains("eblocker-test-vm2"), journal);
        assertTrue(journal.contains("xeblocker-test-vm"), journal);
        assertTrue(journal.contains("eblocker-icap.service"), journal);
        // Syslog prefixes and delimiters are replaced with a consistent host token.
        String dnsErrors = text(entries.get(DiagnosticsReportService.PREFIX + "dns-service-errors.log"));
        assertTrue(dnsErrors.contains(" eblocker-coredns[57132]"), dnsErrors);
        java.util.regex.Matcher tokenMatcher = Pattern.compile("host-\\d+").matcher(dnsErrors);
        assertTrue(tokenMatcher.find(), dnsErrors);
        String token = tokenMatcher.group();
        assertTrue(dnsErrors.matches("(?s).*" + Pattern.quote(token) + " eblocker-coredns\\[57132\\]:.*"),
                dnsErrors);
        assertEquals(3, countToken(dnsErrors, token), dnsErrors);
        assertEquals(5, countToken(journal, token), journal);
        SectionStatus section = report.getManifest().getSections().stream()
                .filter(s -> (DiagnosticsReportService.PREFIX + "dns-service-errors.log").equals(s.getEntryPath()))
                .findFirst().orElseThrow();
        assertEquals(SectionStatus.Status.REDACTED, section.getStatus());
        assertTrue(section.getRedactions().getOrDefault("host", 0) >= 3, section.getRedactions().toString());
        assertTrue(report.getManifest().getRedactionCounts().get("host") >= 8);
        assertEquals(0, report.getManifest().getWithheld().stream()
                .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason())).count());
    }

    @Test
    void hostnameEqualToServicePrefixDoesNotCorruptUnrelatedNamesOrFailVerification() throws IOException {
        String host = "eblocker";
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\n"
                + "unit eblocker-icap.service running\n"
                + "version eBlockerOS 4.6.14 at /etc/eblocker-device.properties\n"));
        fixture.add(entry("journal_catalog.log", ""
                + "Dec 31 12:00:00 eblocker systemd[1]: Starting eblocker-icap.service\n"
                + "Dec 31 12:00:01 eblocker: standalone prefix\n"));
        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, host);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        String status = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        String journal = text(entries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        assertTrue(status != null && status.contains("eblocker-icap.service"), status);
        assertTrue(status.contains("eBlockerOS 4.6.14"), status);
        assertTrue(status.contains("/etc/eblocker-device.properties"), status);
        assertTrue(journal.contains("eblocker-icap.service"), journal);
        Pattern standalone = Pattern.compile("(?<![A-Za-z0-9_-])eblocker(?![A-Za-z0-9_-])");
        assertFalse(standalone.matcher(journal).find(), journal);
        SectionStatus journalSection = report.getManifest().getSections().stream()
                .filter(s -> (DiagnosticsReportService.PREFIX + "journal_catalog.log").equals(s.getEntryPath()))
                .findFirst().orElseThrow();
        assertEquals(SectionStatus.Status.REDACTED, journalSection.getStatus());
        assertEquals(2, journalSection.getRedactions().getOrDefault("host", 0));
        assertEquals(0, report.getManifest().getWithheld().stream()
                .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason())).count());
    }

    @Test
    void verifierDetectsUnredactedOsHostnameButNotSubstringsOrLocalhost() {
        RedactionContext context = new RedactionContext();
        String token = context.registerOsHostname("vmhost");
        assertEquals("host-1", token);
        String syslog = "2026-12-31T12:00:00.123Z vmhost eblocker-coredns[57132]: [ERROR] x";
        Set<String> findings = IndependentResidualScanner.scan(syslog, "dns-service-errors.log", context, true);
        assertTrue(findings.contains("known_value"), findings.toString());
        RedactionVerifier.Result result = RedactionVerifier.check("dns-service-errors.log",
                syslog.getBytes(StandardCharsets.UTF_8), DiagnosticsProfile.SUPPORT, context, TOKEN, true);
        assertFalse(result.isClean());
        assertTrue(result.getCategories().contains("known_value"));

        // Unrelated words containing the hostname as a substring are not flagged.
        Set<String> negative = IndependentResidualScanner.scan(
                "server my-vmhost vmhost_backup vmhost2 xvmhost",
                "journal_catalog.log", context, true);
        assertTrue(negative.isEmpty(), negative.toString());
        // Redaction leaves substring words intact but replaces standalone positions.
        FreeTextRedactor redactor = new FreeTextRedactor(context);
        String output = redactor.redact("vmhost: msg, (vmhost) my-vmhost vmhost_extra end vmhost");
        assertFalse(Pattern.compile("(?<![A-Za-z0-9_-])vmhost(?![A-Za-z0-9_-])").matcher(output).find(), output);
        assertTrue(output.contains("my-vmhost"), output);
        assertTrue(output.contains("vmhost_extra"), output);
        assertTrue(output.contains("host-1: msg, (host-1)"), output);

        // localhost-like and invalid candidates are ignored safely.
        RedactionContext other = new RedactionContext();
        for (String ignored : new String[]{"localhost", "localhost.localdomain", "localdomain", "local",
                "192.0.2.250", "", "bad host", "x"}) {
            assertNull(other.registerOsHostname(ignored), ignored);
        }
        assertTrue(other.verifiableKnownValues().isEmpty());
        assertTrue(IndependentResidualScanner.scan("localhost message", "journal_catalog.log", other, true).isEmpty());
    }

    @Test
    void fqdnHostnameAlsoRedactsAndVerifiesShortSyslogLabel() throws IOException {
        String fqdn = "vmhost.example.test";
        String shortLabel = "vmhost";
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(entry("dns-service-errors.log", ""
                + "2026-12-31T12:00:00.123Z vmhost eblocker-coredns[57132]: [ERROR] lookup 203.0.113.17\n"
                + "2026-12-31T12:00:01.123Z vmhost.example.test eblocker-coredns[57132]: [ERROR] full fqdn\n"));
        fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\n"));
        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, fqdn);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        String dnsErrors = text(entries.get(DiagnosticsReportService.PREFIX + "dns-service-errors.log"));
        assertFalse(Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(shortLabel) + "(?![A-Za-z0-9_-])")
                .matcher(dnsErrors).find(), "short label leaked: " + dnsErrors);
        assertFalse(Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(fqdn) + "(?![A-Za-z0-9_-])")
                .matcher(dnsErrors).find(), "full FQDN leaked: " + dnsErrors);
        String token = Pattern.compile("host-\\d+").matcher(dnsErrors).results()
                .findFirst().map(m -> m.group()).orElseThrow();
        assertTrue(dnsErrors.contains(token + " eblocker-coredns[57132]"), dnsErrors);
        assertTrue(report.getManifest().getRedactionCounts().get("host") >= 2);
        assertEquals(0, report.getManifest().getWithheld().stream()
                .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason())).count());

        // Verifier knows both the full FQDN and the derived short label.
        RedactionContext context = new RedactionContext();
        assertNotNull(context.registerOsHostname(fqdn));
        assertTrue(IndependentResidualScanner.scan(
                "2026-12-31T12:00:00.123Z vmhost eblocker-coredns[1]: x", "dns-service-errors.log", context, true)
                .contains("known_value"));
        assertTrue(IndependentResidualScanner.scan(
                "2026-12-31T12:00:00.123Z vmhost.example.test eblocker-coredns[1]: x",
                "dns-service-errors.log", context, true).contains("known_value"));
        // Neither label is redacted inside unrelated longer tokens.
        String text = new FreeTextRedactor(context).redact(
                "vmhost: msg my-vmhost vmhost_backup // vmhost.example.test. end");
        assertTrue(text.matches("host-\\d+: msg my-vmhost vmhost_backup // host-\\d+\\. end"), text);
        assertTrue(text.contains("my-vmhost"), text);
        assertTrue(text.contains("vmhost_backup"), text);
        assertFalse(Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(shortLabel)
                + "(?![A-Za-z0-9_-])").matcher(text).find(), text);
        assertFalse(text.contains(fqdn + "."), text);
    }

    @Test
    void underscoreHostnameIsRegisteredAndMissingHostnameWarns() throws IOException {
        String host = "my_host";
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(entry("dns-service-errors.log",
                "2026-12-31T12:00:00.123Z my_host eblocker-coredns[1]: [ERROR] lookup 203.0.113.17\n"
                        + "Dec 31 12:00:01 my_host my_host_extra stay\n"));
        fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\n"));
        DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, host);
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        String dns = text(entries.get(DiagnosticsReportService.PREFIX + "dns-service-errors.log"));
        assertFalse(Pattern.compile("(?<![A-Za-z0-9_-])my_host(?![A-Za-z0-9_-])").matcher(dns).find(), dns);
        assertTrue(dns.contains("my_host_extra"), dns);
        assertTrue(dns.contains("host-"), dns);
        assertTrue(report.getManifest().getRedactionCounts().get("host") >= 2);

        RedactionContext context = new RedactionContext();
        assertNotNull(context.registerOsHostname(host));
        assertTrue(IndependentResidualScanner.scan("2026-12-31T12:00:00.123Z my_host eblocker-coredns[1]: x",
                "dns-service-errors.log", context, true).contains("known_value"));

        // Undetermined/invalid hostname yields an explicit SUPPORT warning (non-ASCII rejected fail-safe).
        DiagnosticsReportBuilder.BuiltReport noHost = build(DiagnosticsProfile.SUPPORT, fixture, null);
        assertTrue(noHost.getWarnings().stream().anyMatch(w -> w.contains("OS hostname")), noHost.getWarnings().toString());
        DiagnosticsReportBuilder.BuiltReport nonAscii = build(DiagnosticsProfile.SUPPORT, fixture, "m\u00fcnchen");
        assertTrue(nonAscii.getWarnings().stream().anyMatch(w -> w.contains("OS hostname")),
                nonAscii.getWarnings().toString());
        assertNull(SystemHostname.normalizeCandidate("m\u00fcnchen"));
    }

    @Test
    void tokenShapedHostnamesDoNotCollideWithGeneratedTokens() throws IOException {
        for (String host : new String[]{"host-1", "device-1"}) {
            List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
            fixture.add(entry("dns-service-errors.log",
                    "2026-12-31T12:00:00.123Z " + host + " eblocker-coredns[57132]: [ERROR] lookup 203.0.113.17\n"
                            + "Dec 31 12:00:01 " + host + ": second line\n"));
            fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\n"));
            RedactionContext context = new RedactionContext();
            String token = context.registerOsHostname(host);
            assertNotNull(token);
            assertFalse(token.equalsIgnoreCase(host), "token must differ from raw hostname " + host);
            assertTrue(token.matches("host-\\d+"), token);
            assertTrue(IndependentResidualScanner.scan("2026-12-31T12:00:00.123Z " + host
                    + " eblocker-coredns[1]: x", "dns-service-errors.log", context, true).contains("known_value"),
                    "verifier must catch raw token-shaped hostname " + host);

            DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, host);
            Map<String, byte[]> entries = readZip(report.getZipBytes());
            String dns = text(entries.get(DiagnosticsReportService.PREFIX + "dns-service-errors.log"));
            assertFalse(Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(host) + "(?![A-Za-z0-9_-])")
                    .matcher(dns).find(), host + " leaked: " + dns);
            assertTrue(dns.contains(token + " eblocker-coredns[57132]"), dns);
            assertTrue(dns.contains(token + ": second line"), dns);
            assertEquals(2, report.getManifest().getRedactionCounts().get("host"));
            assertEquals(0, report.getManifest().getWithheld().stream()
                    .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason())).count());
        }
    }

    @Test
    void tokenShapedHostnameMatrixDoesNotCollideOrWithholdStructuredSections() throws IOException {
        String[] hostnames = {"device-1", "client-1", "gw-1", "host-1", "dns-1", "file-1",
                "net-1", "net-1-host-1"};
        for (String host : hostnames) {
            List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
            fixture.add(entry("devices.json", "[{\"id\":\"EBMARK-DEV-001\",\"name\":\"EBMARK-Device-1\","
                    + "\"hardwareAddress\":\"02:1a:2b:3c:4d:5e\",\"ipAddresses\":[\"203.0.113.17\"],"
                    + "\"assignedUser\":\"EBMARK-User-1\"}]"));
            fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\n"
                    + "Gateway: 10.77.88.1\nnameserver 10.77.88.53\nsearch lan.example\n"
                    + "deviceName=EBMARK-Device-1\n"));
            fixture.add(entry("dns-service-errors.log",
                    "2026-12-31T12:00:00.123Z " + host + " eblocker-coredns[1]: [ERROR] cidr 203.0.113.0/24 "
                            + "host 203.0.113.17\n"));
            fixture.add(entry("openvpn.log",
                    "Dec 31 12:00:00 host openvpn[1]: file /etc/openvpn/fixture.conf\n"));

            DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, host);
            Map<String, byte[]> entries = readZip(report.getZipBytes());
            assertTrue(entries.containsKey(DiagnosticsReportService.PREFIX + "devices.json"),
                    host + ": devices.json must be included");
            assertEquals(0, report.getManifest().getWithheld().stream()
                    .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason())).count(),
                    host + ": unexpected verification_failed: " + report.getManifest().getWithheld());
            SectionStatus devicesSection = report.getManifest().getSections().stream()
                    .filter(s -> (DiagnosticsReportService.PREFIX + "devices.json").equals(s.getEntryPath()))
                    .findFirst().orElseThrow();
            assertEquals(SectionStatus.Status.REDACTED, devicesSection.getStatus(), host);

            String dns = text(entries.get(DiagnosticsReportService.PREFIX + "dns-service-errors.log"));
            String status = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
            String devices = text(entries.get(DiagnosticsReportService.PREFIX + "devices.json"));
            String openvpn = text(entries.get(DiagnosticsReportService.PREFIX + "openvpn.log"));
            Pattern standalone = Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(host) + "(?![A-Za-z0-9_-])");
            for (String content : new String[]{dns, status, devices, openvpn}) {
                assertFalse(standalone.matcher(content).find(), host + " leaked in " + content);
            }
            java.util.regex.Matcher hostMatcher = Pattern.compile("(host-\\d+) eblocker-coredns\\[1\\]")
                    .matcher(dns);
            assertTrue(hostMatcher.find(), host + " dns missing host token: " + dns);
            String hostToken = hostMatcher.group(1);
            assertFalse(hostToken.equalsIgnoreCase(host), host + " token equals raw hostname");
            assertTrue(dns.matches("(?s).*net-\\d+/24.*"), host + " CIDR token lost: " + dns);
            String cidr = Pattern.compile("net-\\d+/24").matcher(dns).results().findFirst().orElseThrow().group();
            assertFalse(cidr.equals(hostToken + "/24"), host + " CIDR token rewritten to host token: " + dns);
            java.util.regex.Matcher ipMatcher = Pattern.compile("net-\\d+-host-\\d+").matcher(dns);
            assertTrue(ipMatcher.find(), host + " missing IP token: " + dns);
            String ipToken = ipMatcher.group();
            assertFalse(ipToken.equals(hostToken), host + " IP token equals host token: " + dns);
            assertFalse(ipToken.equalsIgnoreCase(host), host + " IP token equals raw hostname: " + dns);
            if ("net-1-host-1".equals(host)) {
                assertEquals("net-1-host-2", ipToken, host);
            }

            String created = firstGroup("Created by: (client-\\d+)", status, host);
            String gateway = firstGroup("Gateway: (gw-\\d+)", status, host);
            String nameserver = firstGroup("nameserver (dns-\\d+)", status, host);
            String search = firstGroup("search (host-\\d+)", status, host);
            assertNotEquals(hostToken, created, host + " client token merged with host token");
            assertNotEquals(hostToken, gateway, host + " gateway token merged with host token");
            assertNotEquals(hostToken, nameserver, host + " dns token merged with host token");
            assertNotEquals(hostToken, search, host + " search host token merged with host token");
            for (String token : new String[]{created, gateway, nameserver, search}) {
                assertFalse(token.equalsIgnoreCase(host), host + " token equals raw hostname: " + token);
            }
            String deviceName = firstGroup("\"name\":\"(device-\\d+)\"", devices, host);
            assertNotEquals(hostToken, deviceName, host + " device token equals host token");
            assertFalse(deviceName.equalsIgnoreCase(host), host + " device token equals raw hostname");
            assertTrue(devices.contains("\"id\":\"devid-"), devices);
            assertTrue(devices.contains("\"hardwareAddress\":\"mac-"), devices);
            assertTrue(devices.contains("\"assignedUser\":\"user-"), devices);
            String fileToken = firstGroup("/etc/openvpn/(file-\\d+)", openvpn, host);
            assertNotEquals(hostToken, fileToken, host + " file token equals host token");
            assertFalse(fileToken.equalsIgnoreCase(host), host + " file token equals raw hostname");
        }
    }

    @Test
    void dottedFqdnWithUnresolvedShortLabelEmitsWarning() throws IOException {
        for (String fqdn : new String[]{"a.example.test", "x.example.test", "a.b.c"}) {
            String full = SystemHostname.normalizeCandidate(fqdn);
            assertNotNull(full, fqdn);
            assertNull(SystemHostname.shortName(fqdn), fqdn);
            List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
            fixture.add(entry("dns-service-errors.log",
                    "2026-12-31T12:00:00.123Z " + fqdn.substring(0, 1) + " eblocker-coredns[1]: short label\n"
                            + "2026-12-31T12:00:01.123Z " + fqdn + " eblocker-coredns[1]: full label\n"));
            fixture.add(entry("eblocker-status.log", "Created by: 192.0.2.250\n"));
            DiagnosticsReportBuilder.BuiltReport report = build(DiagnosticsProfile.SUPPORT, fixture, fqdn);
            assertTrue(report.getWarnings().stream().anyMatch(w -> w.contains("short hostname label")),
                    fqdn + " warnings: " + report.getWarnings());
            Map<String, byte[]> entries = readZip(report.getZipBytes());
            String dns = text(entries.get(DiagnosticsReportService.PREFIX + "dns-service-errors.log"));
            assertFalse(dns.contains(fqdn), fqdn + " full FQDN leaked: " + dns);
            assertTrue(dns.contains("host-"), dns);
        }
    }

    private static String firstGroup(String regex, String text, String context) {
        java.util.regex.Matcher matcher = Pattern.compile(regex).matcher(text);
        assertTrue(matcher.find(), context + " missing /" + regex + "/ in: " + text);
        return matcher.group(1);
    }

    @Test
    void shortHasNoHostnameAndDetailStaysRaw() throws IOException {
        String host = "fixture-os-host";
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(entry("dns-service-errors.log",
                "2026-12-31T12:00:00.123Z fixture-os-host eblocker-coredns[1]: [ERROR] lookup 203.0.113.17\n"));
        fixture.add(entry("journal_catalog.log",
                "Dec 31 12:00:01 fixture-os-host systemd[1]: hello\n"));

        DiagnosticsReportBuilder.BuiltReport shortReport = build(DiagnosticsProfile.SHORT, fixture, host);
        Map<String, byte[]> shortEntries = readZip(shortReport.getZipBytes());
        for (Map.Entry<String, byte[]> entry : shortEntries.entrySet()) {
            assertFalse(new String(entry.getValue(), StandardCharsets.UTF_8).contains(host),
                    "SHORT leaked hostname in " + entry.getKey());
        }
        assertFalse(previewText(shortReport, DiagnosticsProfile.SHORT).contains(host));

        DiagnosticsReportBuilder.BuiltReport detailReport = build(DiagnosticsProfile.DETAIL, fixture, host);
        Map<String, byte[]> detailEntries = readZip(detailReport.getZipBytes());
        assertTrue(text(detailEntries.get(DiagnosticsReportService.PREFIX + "dns-service-errors.log"))
                .contains(host));
        assertTrue(text(detailEntries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"))
                .contains(host));
        assertFalse(text(detailEntries.get(DiagnosticsReportBuilder.MANIFEST_ENTRY)).contains(host));
        assertFalse(text(detailEntries.get(DiagnosticsReportBuilder.README_ENTRY)).contains(host));
        assertFalse(previewText(detailReport, DiagnosticsProfile.DETAIL).contains(host));
    }

    private static DiagnosticsReportBuilder.RawEntry entry(String path, String content) {
        return new DiagnosticsReportBuilder.RawEntry(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static DiagnosticsReportBuilder.BuiltReport build(DiagnosticsProfile profile,
                                                              List<DiagnosticsReportBuilder.RawEntry> fixture,
                                                              String osHostname) throws IOException {
        return DiagnosticsReportBuilder.build(profile, "report-host-test", "2026-12-31T12:00:00.123Z",
                TOKEN, fixture, "192.0.2.250", osHostname);
    }

    private static String previewText(DiagnosticsReportBuilder.BuiltReport report, DiagnosticsProfile profile) {
        PreviewResponse preview = new PreviewResponse("job-1", profile, DiagnosticsJobState.FINISHED,
                report.getZipBytes().length, report.getFileCount(), report.getManifest(),
                report.getSnippets(), report.getWarnings());
        return new String(JsonHttpSerializer.standard().serialize(preview), StandardCharsets.UTF_8);
    }

    private static String text(byte[] bytes) {
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static int countToken(String text, String token) {
        java.util.regex.Matcher matcher = Pattern.compile(
                "(?<![A-Za-z0-9_-])" + Pattern.quote(token) + "(?![A-Za-z0-9_-])").matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static Map<String, byte[]> readZip(byte[] report) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Path zipFile = Files.createTempFile("hostname-check", ".zip");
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
