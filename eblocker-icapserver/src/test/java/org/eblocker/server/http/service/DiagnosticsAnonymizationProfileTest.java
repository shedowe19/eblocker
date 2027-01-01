package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.http.service.DiagnosticsAnonymizationFixture.Context;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.eblocker.server.http.service.diagnostics.DiagnosticsJobState;
import org.eblocker.server.http.service.diagnostics.DiagnosticsManifest;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportBuilder;
import org.eblocker.server.http.service.diagnostics.MarkerLeakScanner;
import org.eblocker.server.http.service.diagnostics.PreviewResponse;
import org.eblocker.server.http.service.diagnostics.SectionPlanner;
import org.eblocker.server.http.service.diagnostics.SectionStatus;
import org.eblocker.server.http.service.diagnostics.WithheldEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticsAnonymizationProfileTest {
    private static final String PREFIX = DiagnosticsReportService.PREFIX;

    @ParameterizedTest(name = "{0}")
    @EnumSource(DiagnosticsProfile.class)
    void profileMatrixProducesCleanArchiveAndSafePreview(DiagnosticsProfile profile) throws Exception {
        try (Context ctx = new Context()) {
            PreviewResponse preview = ctx.generateToPreview(profile);
            Mockito.verify(ctx.scriptRunner()).runScript(
                    Mockito.eq(DiagnosticsAnonymizationFixture.REPORT_CREATE_SCRIPT), Mockito.anyString(),
                    Mockito.eq(DiagnosticsAnonymizationFixture.SYSTEM_TOKEN),
                    Mockito.eq(DiagnosticsAnonymizationFixture.CLIENT_IP));
            byte[] previewBytes = JsonHttpSerializer.standard().serialize(preview);
            byte[] archive = ctx.downloadCurrent();
            Map<String, byte[]> entries = readZip(archive);

            exportIfRequested(profile, archive, previewBytes);

            assertTrue(preview.getManifest().getGeneratedAt().endsWith(".123456789Z"),
                    "fractional timestamp must survive generatedAt: " + preview.getManifest().getGeneratedAt());
            assertEquals(entries.size(), preview.getFileCount());
            assertEquals(archive.length, preview.getSizeBytes());
            assertManifestConsistency(entries, preview);

            if (profile == DiagnosticsProfile.SHORT || profile == DiagnosticsProfile.SUPPORT) {
                String osHostname = DiagnosticsAnonymizationFixture.OS_HOSTNAME;
                for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                    String text = new String(entry.getValue(), StandardCharsets.ISO_8859_1);
                    assertFalse(text.contains(osHostname),
                            "OS hostname leaked in " + profile + " " + entry.getKey());
                }
                assertFalse(new String(previewBytes, StandardCharsets.ISO_8859_1).contains(osHostname),
                        "OS hostname leaked in " + profile + " preview");
            }
            if (profile == DiagnosticsProfile.SUPPORT) {
                String dnsErrors = text(entries.get(PREFIX + "dns-service-errors.log"));
                assertNotNull(dnsErrors);
                org.junit.jupiter.api.Assertions.assertNotEquals(-1, dnsErrors.indexOf("host-"),
                        "SUPPORT dns-service-errors.log must contain host token");
                assertTrue(dnsErrors.contains("eblocker-coredns[57132]"), dnsErrors);
            }
            MarkerLeakScanner.ScanResult archiveScan = MarkerLeakScanner.scanEntries(entries, profile);
            assertEquals(0, archiveScan.secretHitTotal(), "secret hits in " + profile + ": " + archiveScan.secretHits);
            assertTrue(archiveScan.keyFileHits.isEmpty(), "key-material entries in " + profile + ": "
                    + archiveScan.keyFileHits);
            if (profile == DiagnosticsProfile.DETAIL) {
                // DETAIL raw collected content may contain PII markers by design, but
                // metadata/no-PII entries, entry names and secrets must still be clean.
                for (String markerClass : MarkerLeakScanner.load().markerClasses.keySet()) {
                    assertTrue(archiveScan.rawMarkersPresent.getOrDefault(markerClass, 0) > 0,
                            "DETAIL fixture should exercise raw class " + markerClass);
                }
                assertEquals(0, archiveScan.markerHitTotal(), "enforced marker hits in DETAIL: "
                        + archiveScan.markerHits);
                assertEquals(0, archiveScan.catchAllHits, "enforced catch-all hits in DETAIL");
                assertTrue(archiveScan.rawCatchAllHits > 0, "DETAIL raw content should report informational hits");
                assertTrue(text(entries.get(PREFIX + "unknown.bin")).contains("RAW-UNKNOWN-MARKER-42"));
                assertTrue(archiveScan.isClean(), "DETAIL metadata/secret scan must be clean");
            } else {
                assertEquals(0, archiveScan.markerHitTotal(), "marker hits in " + profile + ": "
                        + archiveScan.markerHits);
                assertEquals(0, archiveScan.catchAllHits, "catch-all marker hits in " + profile);
                assertEquals(0, archiveScan.rawCatchAllHits, "no raw detail hits in " + profile);
                assertTrue(archiveScan.isClean(), "archive must be clean for " + profile);
            }

            MarkerLeakScanner.ScanResult previewScan = MarkerLeakScanner.scanPreview(previewBytes);
            assertEquals(0, previewScan.markerHitTotal(), "preview marker hits in " + profile + ": "
                    + previewScan.markerHits);
            assertEquals(0, previewScan.catchAllHits, "preview catch-all hits in " + profile);
            assertEquals(0, previewScan.secretHitTotal(), "preview secret hits in " + profile);
            assertTrue(previewScan.isClean(), "preview must be clean for " + profile);

            String previewJson = new String(previewBytes, StandardCharsets.UTF_8);
            for (String withheldContent : new String[]{
                    DiagnosticsAnonymizationFixture.UNCLASSIFIED_MARKER,
                    DiagnosticsAnonymizationFixture.UNCLASSIFIED_RAW_MARKER,
                    DiagnosticsAnonymizationFixture.SYSSTAT_MARKER,
                    DiagnosticsAnonymizationFixture.SECRET_KEY_FILE_MATERIAL,
                    DiagnosticsAnonymizationFixture.SECRET_ONLY_PEM_MATERIAL}) {
                assertFalse(previewJson.contains(withheldContent),
                        "preview leaked withheld content marker " + withheldContent);
            }
            assertTrue(preview.getSnippets().size() >= 3 && preview.getSnippets().size() <= 6,
                    "snippet count " + preview.getSnippets().size());

            switch (profile) {
                case SHORT:
                    assertShortProfile(entries, preview);
                    break;
                case SUPPORT:
                    assertSupportProfile(entries, preview, archiveScan);
                    break;
                case DETAIL:
                    assertDetailProfile(entries, preview);
                    break;
                default:
                    throw new AssertionError("unexpected profile " + profile);
            }
        }
    }

    private void assertShortProfile(Map<String, byte[]> entries, PreviewResponse preview) {
        String status = text(entries.get(PREFIX + "eblocker-status.log"));
        assertNotNull(status);
        assertTrue(status.contains("version: 4.6.14"), status);
        assertTrue(status.contains("unit\teblocker-icap.service\tactive"), status);
        assertTrue(status.contains("raw_content: withheld"), status);
        assertFalse(status.contains("EBMARK"));
        assertFalse(status.contains(DiagnosticsAnonymizationFixture.CLIENT_IP));
        assertFalse(status.contains(DiagnosticsAnonymizationFixture.IP1));
        assertFalse(status.contains(DiagnosticsAnonymizationFixture.DEVICE1));
        assertTrue(text(entries.get(PREFIX + "devices.json")).contains("total: 2"));
        assertTrue(text(entries.get(PREFIX + "custom-list-diagnostics.tsv")).contains("UNIVERSAL_RULE\t1"));
        assertTrue(text(entries.get(DiagnosticsReportService.NETTY_POOL_ENTRY)).contains("heap arena(s)"));
        assertTrue(entries.containsKey(PREFIX + "network-packet-info.log"));
        assertTrue(entries.containsKey(DiagnosticsReportService.SYSTEM_LOG_ENTRY));
        assertTrue(text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY)).contains("error_lines: 1"));
        assertFalse(preview.getWarnings().isEmpty());
        assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("Withheld entries")));
        assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("SecretGuard")));

        // SHORT withholds raw logs, DHCP leases, apt/sysstat, key material and unknown entries.
        for (String withheld : new String[]{"journal_catalog.log", "last.txt", "openvpn.log", "dhcpd.leases",
                "certificate-validator.log", "install-eblocker-updates.log",
                "install-eblocker-updates.errors.log", "recover-eblocker-updates.log",
                "recover-eblocker-updates.errors.log", "apt/history.log", "apt/term.log", "apt/term.log.1.gz",
                "sysstat/sa01"}) {
            assertWithheld(entries, preview.getManifest(), withheld, SectionPlanner.REASON_WITHHELD);
        }
        for (String keyMaterial : new String[]{"private.key", "only-pem.log"}) {
            assertWithheld(entries, preview.getManifest(), keyMaterial, SectionPlanner.REASON_KEY_MATERIAL);
        }
        assertWithheld(entries, preview.getManifest(), "unknown.bin", SectionPlanner.REASON_UNCLASSIFIED);
        assertStatus(preview, PREFIX + "eblocker-status.log", SectionStatus.Status.SUMMARY);
        assertStatus(preview, PREFIX + "devices.json", SectionStatus.Status.SUMMARY);
        assertStatus(preview, PREFIX + "network-packet-info.log", SectionStatus.Status.INCLUDED);
    }

    private void assertSupportProfile(Map<String, byte[]> entries, PreviewResponse preview,
                                      MarkerLeakScanner.ScanResult scan) throws Exception {
        assertSupportTokensStableAndDistinct(entries);
        String status = text(entries.get(PREFIX + "eblocker-status.log"));
        assertTrue(status.contains("eBlockerOS"), status);
        assertTrue(status.contains("4.6.14"), status);
        assertTrue(status.contains("my.eblocker.org"), status);
        assertTrue(status.contains("eblocker-icap.service"), status);
        assertTrue(text(entries.get(PREFIX + "custom-list-diagnostics.tsv")).contains("UNIVERSAL_RULE"));
        assertTrue(text(entries.get(DiagnosticsReportService.NETTY_POOL_ENTRY)).contains("heap arena(s)"));

        String journal = text(entries.get(PREFIX + "journal_catalog.log"));
        assertTrue(journal.lines().count() <= 500, "journal lines " + journal.lines().count());
        assertTrue(journal.contains("ERROR early"));
        SectionStatus journalSection = section(preview, PREFIX + "journal_catalog.log");
        assertEquals(Integer.valueOf(650), journalSection.getOriginalLines());
        assertEquals(Integer.valueOf(500), journalSection.getLineLimit());
        assertEquals("tail+severity", journalSection.getCuration());
        SectionStatus aptSection = section(preview, PREFIX + "apt/history.log");
        assertEquals("tail", aptSection.getCuration());
        assertEquals(Integer.valueOf(500), aptSection.getLineLimit());

        for (String withheld : new String[]{"sysstat/sa01", "apt/term.log.1.gz"}) {
            assertWithheld(entries, preview.getManifest(), withheld, SectionPlanner.REASON_WITHHELD);
        }
        for (String keyMaterial : new String[]{"private.key", "only-pem.log"}) {
            assertWithheld(entries, preview.getManifest(), keyMaterial, SectionPlanner.REASON_KEY_MATERIAL);
        }
        assertWithheld(entries, preview.getManifest(), "unknown.bin", SectionPlanner.REASON_UNCLASSIFIED);
        assertFalse(entries.containsKey(PREFIX + "unknown.bin"));
        assertFalse(entries.containsKey(PREFIX + "private.key"));
        assertFalse(entries.containsKey(PREFIX + "only-pem.log"));
        assertStatus(preview, PREFIX + "journal_catalog.log", SectionStatus.Status.REDACTED);
        assertStatus(preview, PREFIX + "eblocker-status.log", SectionStatus.Status.REDACTED);
        assertStatus(preview, PREFIX + "network-packet-info.log", SectionStatus.Status.INCLUDED);
        assertTrue(scan.allowlistedCounts.keySet().containsAll(Set.of("version", "architecture", "unit",
                "netty_pool", "finding", "public_documentation_host")),
                "allowlisted remnants " + scan.allowlistedCounts.keySet());
        assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("500 lines")));
    }

    private void assertDetailProfile(Map<String, byte[]> entries, PreviewResponse preview) {
        String status = text(entries.get(PREFIX + "eblocker-status.log"));
        assertTrue(status.contains(DiagnosticsAnonymizationFixture.DEVICE1), status);
        assertTrue(status.contains(DiagnosticsAnonymizationFixture.IP1), status);
        assertTrue(status.contains(DiagnosticsAnonymizationFixture.CLIENT_IP), status);
        assertTrue(status.contains("[excluded-secret]"), status);
        String journal = text(entries.get(PREFIX + "journal_catalog.log"));
        assertTrue(journal.contains(DiagnosticsAnonymizationFixture.DEVICE1));
        assertTrue(journal.contains(DiagnosticsAnonymizationFixture.IP1));
        assertTrue(journal.contains(DiagnosticsAnonymizationFixture.URL));
        String systemLog = text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY));
        assertTrue(systemLog.contains("[excluded-secret]"));
        assertFalse(systemLog.contains(DiagnosticsAnonymizationFixture.SECRET_PASSWORD_2));
        assertFalse(systemLog.contains(DiagnosticsAnonymizationFixture.SECRET_LICENSE_KEY));
        assertFalse(systemLog.contains(DiagnosticsAnonymizationFixture.SYSTEM_TOKEN));
        assertTrue(text(entries.get(PREFIX + "unknown.bin"))
                .contains(DiagnosticsAnonymizationFixture.UNCLASSIFIED_MARKER));
        assertTrue(entries.containsKey(PREFIX + "sysstat/sa01"));
        assertFalse(entries.containsKey(PREFIX + "private.key"));
        assertFalse(entries.containsKey(PREFIX + "only-pem.log"));
        assertWithheld(entries, preview.getManifest(), "private.key", SectionPlanner.REASON_KEY_MATERIAL);
        assertWithheld(entries, preview.getManifest(), "only-pem.log", SectionPlanner.REASON_KEY_MATERIAL);
        assertStatus(preview, PREFIX + "unknown.bin", SectionStatus.Status.UNCLASSIFIED);
        assertStatus(preview, PREFIX + "eblocker-status.log", SectionStatus.Status.REDACTED);
        assertStatus(preview, PREFIX + "sysstat/sa01", SectionStatus.Status.INCLUDED);
        assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("DETAIL")));
        assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("raw local")));
        assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("SecretGuard")));
    }

    @Test
    void supportProfileTokenConsistencyIsStableAcrossEntries() throws Exception {
        try (Context ctx = new Context()) {
            ctx.generateToPreview(DiagnosticsProfile.SUPPORT);
            Map<String, byte[]> entries = readZip(ctx.downloadCurrent());
            assertSupportTokensStableAndDistinct(entries);
        }
    }

    private static void assertSupportTokensStableAndDistinct(Map<String, byte[]> entries) throws Exception {
        JsonNode devices = new ObjectMapper().readTree(entries.get(PREFIX + "devices.json"));
        assertEquals(2, devices.size());
        String deviceToken = devices.get(0).get("name").asText();
        String hostToken = devices.get(0).get("hostname").asText();
        String ipToken = devices.get(0).get("ipAddresses").get(0).asText();
        String ipv6Token = devices.get(0).get("ipAddresses").get(1).asText();
        String devidToken = devices.get(0).get("id").asText();
        String macToken = devices.get(0).get("hardwareAddress").asText();
        String userToken = devices.get(0).get("assignedUser").asText();
        String serialToken = devices.get(0).get("serial").asText();
        assertEquals("device-1", deviceToken);
        assertTrue(hostToken.matches("host-\\d+"), hostToken);
        assertTrue(ipToken.matches("net-\\d+-host-\\d+"), ipToken);
        assertTrue(ipv6Token.matches("net-\\d+-host-\\d+"), ipv6Token);
        assertTrue(devidToken.matches("devid-\\d+"), devidToken);
        assertTrue(macToken.matches("mac-\\d+"), macToken);
        assertTrue(userToken.matches("user-\\d+"), userToken);
        assertTrue(serialToken.matches("serial-\\d+"), serialToken);

        assertNotEquals(deviceToken, devices.get(1).get("name").asText());
        assertNotEquals(hostToken, devices.get(1).get("hostname").asText());
        assertNotEquals(devidToken, devices.get(1).get("id").asText());
        assertNotEquals(macToken, devices.get(1).get("hardwareAddress").asText());
        String ip2Token = devices.get(1).get("ipAddresses").get(0).asText();
        String ip3Token = devices.get(1).get("ipAddresses").get(1).asText();
        assertTrue(ip2Token.matches("net-\\d+-host-\\d+"), ip2Token);
        assertTrue(ip3Token.matches("net-\\d+-host-\\d+"), ip3Token);
        assertNotEquals(ipToken, ip2Token);
        String ipNet = ipToken.substring(0, ipToken.indexOf("-host-"));
        String ip2Net = ip2Token.substring(0, ip2Token.indexOf("-host-"));
        String ip3Net = ip3Token.substring(0, ip3Token.indexOf("-host-"));
        assertEquals(ipNet, ip2Net, "same /24 IPv4 addresses share net token");
        assertNotEquals(ipNet, ip3Net, "different /24 gets a different net token");

        String status = text(entries.get(PREFIX + "eblocker-status.log"));
        String journal = text(entries.get(PREFIX + "journal_catalog.log"));
        String iptables = text(entries.get(PREFIX + "iptables.txt"));
        String leases = text(entries.get(PREFIX + "dhcpd.leases"));
        assertTrue(status.contains("Created by: client-1"), status);
        assertTrue(status.contains("Gateway: gw-1"), status);
        assertTrue(status.contains("nameserver dns-1"), status);
        assertTrue(status.contains(deviceToken), "status missing " + deviceToken);
        assertTrue(status.contains(macToken), "status missing " + macToken);
        assertTrue(journal.contains(deviceToken), "journal missing " + deviceToken);
        assertTrue(journal.contains(ipToken), "journal missing " + ipToken);
        assertTrue(iptables.contains(ipToken), "iptables missing " + ipToken);
        assertTrue(iptables.contains(macToken), "iptables missing " + macToken);
        assertTrue(leases.contains(macToken), "leases missing " + macToken);
        assertTrue(leases.contains(hostToken), "leases missing " + hostToken);
        for (String tokenPrefix : new String[]{"ssid-", "url-", "user-", "file-", "resolver-",
                "list-", "client-", "gw-", "dns-"}) {
            assertTrue(journal.contains(tokenPrefix) || status.contains(tokenPrefix),
                    "missing token class " + tokenPrefix);
        }
        assertTrue(journal.matches("(?s).*BSSID=(?:mac|bssid)-\\d+.*"), "BSSID must be tokenized");
        assertTrue(status.matches("(?s).*bssid (?:mac|bssid)-\\d+.*"), "BSSID in status must be tokenized");
    }

    @Test
    void unclassifiedEntryFailsClosedInShortAndSupportAndIsMarkedInDetail() throws Exception {
        for (DiagnosticsProfile profile : new DiagnosticsProfile[]{DiagnosticsProfile.SHORT,
                DiagnosticsProfile.SUPPORT}) {
            try (Context ctx = new Context()) {
                ctx.addExtraScriptEntry("new-module.log",
                        "EBMARK-New-Module 203.0.113.17 " + DiagnosticsAnonymizationFixture.DEVICE1 + "\n");
                PreviewResponse preview = ctx.generateToPreview(profile);
                byte[] previewBytes = JsonHttpSerializer.standard().serialize(preview);
                Map<String, byte[]> entries = readZip(ctx.downloadCurrent());
                assertFalse(entries.containsKey(PREFIX + "new-module.log"));
                assertWithheld(entries, preview.getManifest(), "new-module.log",
                        SectionPlanner.REASON_UNCLASSIFIED);
                MarkerLeakScanner.ScanResult scan = MarkerLeakScanner.scanEntries(entries, profile);
                assertTrue(scan.isClean(), "archive must be clean for " + profile);
                assertEquals(0, scan.markerHitTotal());
                assertEquals(0, scan.catchAllHits);
                assertEquals(0, scan.secretHitTotal());
                MarkerLeakScanner.ScanResult previewScan = MarkerLeakScanner.scanPreview(previewBytes);
                assertTrue(previewScan.isClean(), "preview must be clean for " + profile);
                assertFalse(new String(previewBytes, StandardCharsets.UTF_8).contains("EBMARK-New-Module"));
            }
        }

        try (Context ctx = new Context()) {
            ctx.addExtraScriptEntry("new-module.log",
                    "EBMARK-New-Module 203.0.113.17 password=" + DiagnosticsAnonymizationFixture.SECRET_PW + "\n");
            PreviewResponse preview = ctx.generateToPreview(DiagnosticsProfile.DETAIL);
            byte[] previewBytes = JsonHttpSerializer.standard().serialize(preview);
            Map<String, byte[]> entries = readZip(ctx.downloadCurrent());
            assertTrue(entries.containsKey(PREFIX + "new-module.log"));
            String content = text(entries.get(PREFIX + "new-module.log"));
            assertTrue(content.contains("EBMARK-New-Module"));
            assertFalse(content.contains(DiagnosticsAnonymizationFixture.SECRET_PW));
            assertTrue(content.contains("[excluded-secret]"));
            assertStatus(preview, PREFIX + "new-module.log", SectionStatus.Status.UNCLASSIFIED);
            assertTrue(MarkerLeakScanner.scanPreview(previewBytes).isClean());
        }
    }

    @Test
    void downloadRequiresMatchingJobIdBeforePreviewAndRejectsExpiredOrWrongJobId() throws Exception {
        try (Context ctx = new Context()) {
            DiagnosticsReportService service = ctx.service();
            assertThrows(NotFoundException.class, () -> service.downloadReport(null));
            assertThrows(NotFoundException.class, () -> service.downloadReport("wrong-job"));
            assertThrows(NotFoundException.class, () -> service.getPreview());

            // Running job: download by jobId is still a conflict (not downloadable before FINISHED/preview).
            Runnable running = ctx.startAndCapture(DiagnosticsProfile.SHORT);
            String runningJobId = service.getStatus().getJobId();
            assertThrows(ConflictException.class, () -> service.downloadReport(runningJobId));
            assertThrows(ConflictException.class, () -> service.getPreview());
            running.run();
            assertEquals(DiagnosticsJobState.FINISHED, service.getStatus().getState());

            PreviewResponse preview = service.getPreview();
            assertEquals(runningJobId, preview.getJobId());
            assertEquals(1, ctx.diagnosticDirs().size());
            assertThrows(NotFoundException.class, () -> service.downloadReport(null));
            assertThrows(NotFoundException.class, () -> service.downloadReport(""));
            assertThrows(NotFoundException.class, () -> service.downloadReport("wrong-job"));
            byte[] archive = service.downloadReport(runningJobId);
            assertTrue(archive.length > 0);
            assertTrue(ctx.diagnosticDirs().isEmpty(), "artifact must be deleted after download");
            assertThrows(NotFoundException.class, () -> service.downloadReport(runningJobId));
            assertThrows(NotFoundException.class, () -> service.getPreview());

            // Expired job: matching jobId is rejected (409) and artifact directory is removed.
            Runnable expiring = ctx.startAndCapture(DiagnosticsProfile.SUPPORT);
            String expiringJobId = service.getStatus().getJobId();
            expiring.run();
            assertEquals(DiagnosticsJobState.FINISHED, service.getStatus().getState());
            assertNotNull(service.getPreview());
            assertEquals(1, ctx.diagnosticDirs().size());
            ctx.advanceClock(Duration.ofMinutes(15).plusSeconds(1));
            assertEquals(DiagnosticsJobState.EXPIRED, service.getStatus().getState());
            assertTrue(ctx.diagnosticDirs().isEmpty(), "artifact must be deleted on expiry");
            assertThrows(ConflictException.class, () -> service.downloadReport(expiringJobId));
            assertThrows(ConflictException.class, () -> service.getPreview());
            assertThrows(NotFoundException.class, () -> service.downloadReport("wrong-job"));
        }
    }

    @Test
    void artifactIsDeletedAfterDownloadCancelAndExpiry() throws Exception {
        // download
        try (Context ctx = new Context()) {
            ctx.generateToPreview(DiagnosticsProfile.SHORT);
            assertEquals(1, ctx.diagnosticDirs().size());
            byte[] archive = ctx.downloadCurrent();
            assertTrue(archive.length > 0);
            assertTrue(ctx.diagnosticDirs().isEmpty());
            assertNull(ctx.service().getStatus().getError());
        }
        // cancel (finished job)
        try (Context ctx = new Context()) {
            ctx.generateToPreview(DiagnosticsProfile.SUPPORT);
            String jobId = ctx.service().getStatus().getJobId();
            assertEquals(1, ctx.diagnosticDirs().size());
            ctx.service().cancel();
            assertEquals(DiagnosticsJobState.CANCELLED, ctx.service().getStatus().getState());
            assertTrue(ctx.diagnosticDirs().isEmpty());
            assertThrows(ConflictException.class, () -> ctx.service().getPreview());
            assertThrows(ConflictException.class, () -> ctx.service().downloadReport(jobId));
        }
        // expiry
        try (Context ctx = new Context()) {
            ctx.generateToPreview(DiagnosticsProfile.DETAIL);
            String jobId = ctx.service().getStatus().getJobId();
            assertEquals(1, ctx.diagnosticDirs().size());
            ctx.advanceClock(Duration.ofMinutes(15).plusSeconds(1));
            assertEquals(DiagnosticsJobState.EXPIRED, ctx.service().getStatus().getState());
            assertTrue(ctx.diagnosticDirs().isEmpty());
            assertThrows(ConflictException.class, () -> ctx.service().downloadReport(jobId));
        }
    }

    @Test
    void fixtureCoversEveryRuleClassSecretPatternAndAllowlistedRemnant() {
        MarkerLeakScanner.Rules rules = MarkerLeakScanner.load();
        Map<String, byte[]> raw = new LinkedHashMap<>();
        for (DiagnosticsReportBuilder.RawEntry rawEntry : DiagnosticsAnonymizationFixture.rawEntries()) {
            raw.put(rawEntry.getRelativePath(), rawEntry.getContent());
        }
        MarkerLeakScanner.ScanResult scan = MarkerLeakScanner.scanRawEntries(raw);
        String allFixtureText = raw.values().stream()
                .map(bytes -> new String(bytes, StandardCharsets.UTF_8))
                .collect(Collectors.joining("\n"));
        Set<String> classes = rules.markerClasses.keySet();
        for (String markerClass : classes) {
            assertTrue(scan.rawMarkersPresent.getOrDefault(markerClass, 0) > 0,
                    "fixture does not exercise marker class " + markerClass);
        }
        // Per-literal coverage: class totals must not hide a seeded form that no pattern matches.
        for (Map.Entry<String, List<String>> entry : requiredMarkerLiterals().entrySet()) {
            for (String value : entry.getValue()) {
                assertTrue(allFixtureText.contains(value),
                        "fixture missing seeded marker literal for " + entry.getKey() + ": " + value);
                assertMatchedByClass(rules, entry.getKey(), value);
            }
        }
        for (String secretValue : requiredSecretValues()) {
            assertTrue(allFixtureText.contains(secretValue), "fixture missing secret value " + secretValue);
            assertMatchedBySecret(rules, secretValue);
        }
        for (MarkerLeakScanner.SecretRule rule : rules.secretRules) {
            assertTrue(scan.secretHits.getOrDefault(rule.id, 0) > 0,
                    "fixture does not exercise secret rule " + rule.id);
        }
        assertTrue(rules.keyFileName.matcher(PREFIX + "private.key").find());
        for (java.util.List<String> values : rules.allowlisted.values()) {
            for (String value : values) {
                assertTrue(allFixtureText.contains(value), "fixture missing allowlisted remnant " + value);
            }
        }
        assertTrue(scan.rawMarkerTotal() > 0);
        assertTrue(scan.rawMarkersPresent.get("admin_client_ip") > 0);
        assertTrue(scan.secretHitTotal() > 0);
        assertTrue(scan.rawCatchAllHits > 0);
        assertTrue(allFixtureText.contains(DiagnosticsAnonymizationFixture.SYSTEM_TOKEN));
        assertTrue(allFixtureText.contains(DiagnosticsAnonymizationFixture.UNCLASSIFIED_MARKER));
    }

    @Test
    void leakedFixtureLiteralsAreCaughtByJvmScannerRules() {
        MarkerLeakScanner.Rules rules = MarkerLeakScanner.load();
        for (Map.Entry<String, List<String>> entry : requiredMarkerLiterals().entrySet()) {
            for (String value : entry.getValue()) {
                Map<String, byte[]> leaked = new LinkedHashMap<>();
                leaked.put(PREFIX + "eblocker-status.log",
                        ("leaked " + value + "\n").getBytes(StandardCharsets.UTF_8));
                MarkerLeakScanner.ScanResult scan = MarkerLeakScanner.scanEntries(leaked, DiagnosticsProfile.SHORT);
                assertTrue(scan.markerHits.getOrDefault(entry.getKey(), 0) > 0,
                        "rules did not catch " + entry.getKey() + " literal " + value + ": " + scan.markerHits);
                assertFalse(scan.isClean(), "leaked literal must fail scan: " + value);
                assertEquals(0, scan.secretHitTotal(), "literal must not need secret patterns: " + value);
                assertTrue(rules.markerClasses.get(entry.getKey()).stream()
                                .anyMatch(pattern -> pattern.matcher(value).find()),
                        "rules pattern does not match " + value);
            }
        }
        for (String secretValue : requiredSecretValues()) {
            Map<String, byte[]> leaked = new LinkedHashMap<>();
            leaked.put(PREFIX + "eblocker-status.log",
                    ("leaked " + secretValue + "\n").getBytes(StandardCharsets.UTF_8));
            MarkerLeakScanner.ScanResult scan = MarkerLeakScanner.scanEntries(leaked, DiagnosticsProfile.SHORT);
            assertTrue(scan.secretHitTotal() > 0, "rules did not catch secret value " + secretValue);
            assertFalse(scan.isClean());
        }
    }

    @Test
    void detailMetadataEntriesAndEntryNamesAreMarkerScannedByJvmMirror() {
        byte[] markerContent = ("EBMARK-Device-Laptop-Alice 203.0.113.17\n")
                .getBytes(StandardCharsets.UTF_8);
        for (String metadataEntry : new String[]{DiagnosticsReportBuilder.README_ENTRY,
                DiagnosticsReportBuilder.MANIFEST_ENTRY, PREFIX + "netty-pool.txt",
                PREFIX + "network-packet-info.log"}) {
            Map<String, byte[]> entries = new LinkedHashMap<>();
            entries.put(metadataEntry, markerContent);
            entries.put(PREFIX + "eblocker-status.log", "raw collected line\n".getBytes(StandardCharsets.UTF_8));
            MarkerLeakScanner.ScanResult scan = MarkerLeakScanner.scanEntries(entries, DiagnosticsProfile.DETAIL);
            assertFalse(scan.isClean(), metadataEntry + " marker leak must fail DETAIL scan");
            assertTrue(scan.markerHitTotal() > 0, metadataEntry);
            assertTrue(scan.catchAllHits > 0, metadataEntry);
        }
        Map<String, byte[]> rawOnly = new LinkedHashMap<>();
        rawOnly.put(PREFIX + "eblocker-status.log", markerContent);
        MarkerLeakScanner.ScanResult rawScan = MarkerLeakScanner.scanEntries(rawOnly, DiagnosticsProfile.DETAIL);
        assertTrue(rawScan.isClean(), "raw collected DETAIL content stays informational");
        assertTrue(rawScan.rawMarkerTotal() > 0);
        assertTrue(rawScan.rawCatchAllHits > 0);
        assertEquals(0, rawScan.markerHitTotal());
        assertEquals(0, rawScan.catchAllHits);

        Map<String, byte[]> badName = new LinkedHashMap<>();
        badName.put(PREFIX + "EBMARK-Device-Laptop-Alice.log", new byte[0]);
        MarkerLeakScanner.ScanResult nameScan = MarkerLeakScanner.scanEntries(badName, DiagnosticsProfile.DETAIL);
        assertFalse(nameScan.isClean(), "marker in entry name must fail DETAIL scan");
        assertTrue(nameScan.catchAllHits > 0);
    }

    @Test
    void keyFilePathEntryIsDetectedByJvmMirror() {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put(PREFIX + "private.key", "dummy\n".getBytes(StandardCharsets.UTF_8));
        MarkerLeakScanner.ScanResult scan = MarkerLeakScanner.scanEntries(entries, DiagnosticsProfile.DETAIL);
        assertFalse(scan.isClean());
        assertEquals(List.of(PREFIX + "private.key"), scan.keyFileHits);
    }

    @Test
    void secretRulesIgnoreOrdinaryProseButCatchRealCredentialShapes() {
        MarkerLeakScanner.Rules rules = MarkerLeakScanner.load();
        for (String prose : new String[]{
                "2026-12-31T12:00:02 warn Basic authentication.",
                "Basic configuration.",
                "Basic connectivity.",
                "Bearer documentation.",
                "Bearer provisioning.",
                "Basic /usr/share/eblocker/config",
                "Bearer token",
                "Basic auth",
                "Bearer authentication.",
                "Basic credentials required",
                "Basic authorization failed",
                "Bearer scheme supported",
                "Basic misconfiguration.",
                "Bearer misconfiguration.",
                "Basic interoperability.",
                "Bearer misinterpretation.",
                "Basic configuration-file.",
                "Basic configuration-based login.",
                "Basic authentication-backend.",
                "Bearer authorization-header.",
                "Bearer tokens-are-required."}) {
            assertFalse(rules.secretRules.stream().anyMatch(rule -> rule.pattern.matcher(prose).find()),
                    "false positive on prose: " + prose);
        }
        for (String credential : new String[]{
                "Authorization: Bearer EBMARK-BEARER-TOKEN",
                "Authorization: Bearer token-abc123456789",
                "Authorization: Bearer auth-token-abcdef123456",
                "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.sig",
                "Authorization: Basic dXNlcjpwYXNzd29yZA==",
                "inline Bearer AbCdEf1234567890",
                "inline Basic dXNlcjpwYXNz",
                "inline Bearer abcdef1234567890",
                "Authorization: Bearer abcdefghijklmnop",
                "Bearer auth-token-abcdef123456",
                "Bearer error-abc123456789",
                "Bearer required-xyz123456789",
                "Bearer scheme-abc123456789",
                "standalone eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig",
                "password=changeme",
                "API_KEY=example",
                "secret=value",
                "password=Hunter2Secret"}) {
            assertTrue(rules.secretRules.stream().anyMatch(rule -> rule.pattern.matcher(credential).find()),
                    "credential not detected: " + credential);
        }
    }

    @Test
    void exportedArchiveAndPreviewAreSelfConsistentWhenExportDirIsSet() throws Exception {
        // Always generates via the real service; if -Ddiagnostics.export.dir is set, the
        // parameterized test writes <PROFILE>.zip and preview-<PROFILE>.json for the Python scanner.
        try (Context ctx = new Context()) {
            PreviewResponse preview = ctx.generateToPreview(DiagnosticsProfile.SHORT);
            byte[] previewBytes = JsonHttpSerializer.standard().serialize(preview);
            byte[] archive = ctx.downloadCurrent();
            exportIfRequested(DiagnosticsProfile.SHORT, archive, previewBytes);
            Path exportDir = exportDirIfConfigured();
            if (exportDir != null) {
                assertTrue(Files.isRegularFile(exportDir.resolve("SHORT.zip")));
                assertTrue(Files.isRegularFile(exportDir.resolve("preview-SHORT.json")));
                assertEquals(archive.length, Files.size(exportDir.resolve("SHORT.zip")));
                assertArrayEquals(previewBytes, Files.readAllBytes(exportDir.resolve("preview-SHORT.json")));
            }
            Map<String, byte[]> entries = readZip(archive);
            assertManifestConsistency(entries, preview);
        }
    }

    // ---- helpers ----

    private static Map<String, List<String>> requiredMarkerLiterals() {
        Map<String, List<String>> required = new LinkedHashMap<>();
        required.put("admin_client_ip", List.of(DiagnosticsAnonymizationFixture.CLIENT_IP));
        required.put("ipv4", List.of(
                DiagnosticsAnonymizationFixture.GATEWAY,
                DiagnosticsAnonymizationFixture.DNS_SERVER,
                DiagnosticsAnonymizationFixture.LAN_HOST_IP,
                DiagnosticsAnonymizationFixture.EXTRA_LAN_IP,
                DiagnosticsAnonymizationFixture.LAN_SUBNET,
                DiagnosticsAnonymizationFixture.IP1,
                DiagnosticsAnonymizationFixture.IP2,
                DiagnosticsAnonymizationFixture.IP3,
                DiagnosticsAnonymizationFixture.NAT64_EMBEDDED_IPV4,
                "203.0.113.0",
                "10.77.88.255"));
        required.put("ipv6", List.of(
                DiagnosticsAnonymizationFixture.IPV6_1,
                DiagnosticsAnonymizationFixture.IPV6_FULL,
                DiagnosticsAnonymizationFixture.IPV6_UPPER,
                DiagnosticsAnonymizationFixture.IPV6_UPPER_SHORT_PREFIX,
                "[" + DiagnosticsAnonymizationFixture.IPV6_1 + "]:443",
                DiagnosticsAnonymizationFixture.IPV6_ZONE,
                "fe80::1",
                DiagnosticsAnonymizationFixture.IPV6_MAPPED,
                DiagnosticsAnonymizationFixture.IPV6_NAT64,
                DiagnosticsAnonymizationFixture.IPV6_1 + "/64",
                "2001:db8:102:304::/64"));
        required.put("mac_bssid", List.of(
                DiagnosticsAnonymizationFixture.MAC1,
                DiagnosticsAnonymizationFixture.MAC1_DASH,
                DiagnosticsAnonymizationFixture.MAC1_DOTTED,
                DiagnosticsAnonymizationFixture.MAC2,
                DiagnosticsAnonymizationFixture.BSSID));
        required.put("names", List.of(
                DiagnosticsAnonymizationFixture.DEVICE1,
                DiagnosticsAnonymizationFixture.DEVICE2,
                DiagnosticsAnonymizationFixture.HOST1,
                DiagnosticsAnonymizationFixture.HOST2,
                DiagnosticsAnonymizationFixture.USER1,
                DiagnosticsAnonymizationFixture.USER2,
                DiagnosticsAnonymizationFixture.SSID,
                DiagnosticsAnonymizationFixture.LIST,
                DiagnosticsAnonymizationFixture.RESOLVER,
                DiagnosticsAnonymizationFixture.RESOLVER2,
                DiagnosticsAnonymizationFixture.PROVIDER,
                DiagnosticsAnonymizationFixture.ZONE_DESCRIPTION,
                DiagnosticsAnonymizationFixture.FILE1,
                DiagnosticsAnonymizationFixture.FILE2,
                DiagnosticsAnonymizationFixture.DHCP_UID));
        required.put("dns_targets_urls", List.of(
                DiagnosticsAnonymizationFixture.HOST_TARGET,
                DiagnosticsAnonymizationFixture.HOST_SEARCH,
                DiagnosticsAnonymizationFixture.HOST_ZONE,
                DiagnosticsAnonymizationFixture.URL,
                DiagnosticsAnonymizationFixture.EMAIL));
        required.put("identifiers", List.of(
                DiagnosticsAnonymizationFixture.SERIAL,
                DiagnosticsAnonymizationFixture.DEVID,
                DiagnosticsAnonymizationFixture.DEVID2,
                DiagnosticsAnonymizationFixture.REGISTRAR,
                DiagnosticsAnonymizationFixture.SOURCE_HOST,
                DiagnosticsAnonymizationFixture.TASK1,
                DiagnosticsAnonymizationFixture.TASK2));
        return required;
    }

    private static List<String> requiredSecretValues() {
        return List.of(
                DiagnosticsAnonymizationFixture.SECRET_PASSWORD,
                DiagnosticsAnonymizationFixture.SECRET_PASSWORD_2,
                DiagnosticsAnonymizationFixture.SECRET_PW,
                DiagnosticsAnonymizationFixture.SECRET_BEARER,
                DiagnosticsAnonymizationFixture.SECRET_JWT,
                DiagnosticsAnonymizationFixture.SECRET_PEM_MATERIAL,
                DiagnosticsAnonymizationFixture.SECRET_STATIC_KEY_MATERIAL,
                DiagnosticsAnonymizationFixture.SECRET_PSK,
                DiagnosticsAnonymizationFixture.SECRET_LICENSE_KEY,
                DiagnosticsAnonymizationFixture.SECRET_KEY_FILE_MATERIAL,
                DiagnosticsAnonymizationFixture.SECRET_ONLY_PEM_MATERIAL,
                DiagnosticsAnonymizationFixture.SECRET_DEVICE_CREDENTIAL,
                DiagnosticsAnonymizationFixture.SECRET_LICENSE_CREDENTIAL,
                DiagnosticsAnonymizationFixture.SECRET_JOURNAL_TOKEN,
                DiagnosticsAnonymizationFixture.SECRET_EVENT_PASSWORD,
                DiagnosticsAnonymizationFixture.SYSTEM_TOKEN);
    }

    private static void assertMatchedByClass(MarkerLeakScanner.Rules rules, String markerClass, String value) {
        assertTrue(rules.markerClasses.containsKey(markerClass), "unknown marker class " + markerClass);
        boolean matched = rules.markerClasses.get(markerClass).stream()
                .anyMatch(pattern -> pattern.matcher(value).find());
        assertTrue(matched, "rules.json class " + markerClass + " does not match seeded value " + value);
    }

    private static void assertMatchedBySecret(MarkerLeakScanner.Rules rules, String value) {
        boolean matched = rules.secretRules.stream()
                .anyMatch(rule -> rule.pattern.matcher(value).find());
        assertTrue(matched, "rules.json secret patterns do not match fixture secret " + value);
    }

    private static Path exportDirIfConfigured() {
        String configured = System.getProperty("diagnostics.export.dir");
        if (configured == null || configured.isBlank()) {
            return null;
        }
        Path exportDir = Paths.get(configured);
        if (!exportDir.isAbsolute()) {
            exportDir = Paths.get(System.getProperty("user.dir")).resolve(exportDir);
        }
        return exportDir;
    }

    private static void exportIfRequested(DiagnosticsProfile profile, byte[] archive, byte[] previewJson)
            throws IOException {
        Path exportDir = exportDirIfConfigured();
        if (exportDir == null) {
            return;
        }
        Files.createDirectories(exportDir);
        Files.write(exportDir.resolve(profile.name() + ".zip"), archive);
        Files.write(exportDir.resolve("preview-" + profile.name() + ".json"), previewJson);
    }

    private static JsonNode assertManifestConsistency(Map<String, byte[]> entries, PreviewResponse preview)
            throws Exception {
        byte[] manifestBytes = entries.get(DiagnosticsReportBuilder.MANIFEST_ENTRY);
        assertNotNull(manifestBytes, "manifest.json missing");
        assertTrue(entries.containsKey(DiagnosticsReportBuilder.README_ENTRY), "README.txt missing");
        String manifestJson = new String(manifestBytes, StandardCharsets.UTF_8);
        JsonNode root = new ObjectMapper().readTree(manifestJson);
        assertEquals(DiagnosticsManifest.CURRENT_SCHEMA_VERSION, root.get("schemaVersion").asInt());
        assertEquals(2, root.get("schemaVersion").asInt());
        assertEquals(preview.getProfile().name(), root.get("profile").asText());
        assertEquals(preview.getProfile().getScope().name(), root.get("scope").asText());
        assertEquals(preview.getProfile().getAnonymization().name(), root.get("anonymization").asText());
        assertEquals(preview.getManifest().getReportId(), root.get("reportId").asText());
        String manifestSha = root.get("manifestSha256").asText();
        assertEquals(preview.getManifest().getManifestSha256(), manifestSha);
        String marker = "\"manifestSha256\":\"" + manifestSha + "\"";
        assertTrue(manifestJson.contains(marker), "manifestSha256 field not serialized as expected");
        assertEquals(manifestSha, DiagnosticsReportBuilder.sha256Hex(
                manifestJson.replace(marker, "\"manifestSha256\":\"\"").getBytes(StandardCharsets.UTF_8)));

        MarkerLeakScanner.Rules rules = MarkerLeakScanner.load();
        Set<String> sectionPaths = new HashSet<>();
        Set<String> withheldSectionPaths = new HashSet<>();
        boolean readmeSection = false;
        JsonNode sections = root.get("sections");
        assertTrue(sections.isArray() && sections.size() > 0);
        for (JsonNode section : sections) {
            String sectionId = section.get("id").asText();
            String entryPath = section.get("entryPath").asText();
            String status = section.get("status").asText();
            assertTrue(sectionPaths.add(entryPath), "duplicate section " + entryPath);
            assertTrue(rules.knownSectionIds.contains(sectionId)
                            || rules.sectionIdPrefixes.stream()
                            .anyMatch(prefix -> sectionId.startsWith(prefix) && sectionId.length() > prefix.length()),
                    "section id not in registry: " + sectionId);
            assertTrue(entryPath.startsWith(PREFIX), "entry outside prefix: " + entryPath);
            assertNotEquals(DiagnosticsReportBuilder.MANIFEST_ENTRY, entryPath);
            if (DiagnosticsReportBuilder.README_ENTRY.equals(entryPath)) {
                readmeSection = true;
                assertNotEquals("WITHHELD", status);
            }
            if ("WITHHELD".equals(status)) {
                withheldSectionPaths.add(entryPath);
                assertFalse(entries.containsKey(entryPath), "withheld entry present: " + entryPath);
                assertEquals(0, section.get("bytes").asLong());
                JsonNode shaNode = section.get("sha256");
                assertTrue(shaNode == null || shaNode.isNull() || shaNode.asText().isEmpty());
                assertTrue(section.get("withheldCount").asInt() >= 1);
                assertTrue(preview.getManifest().getWithheld().stream()
                                .anyMatch(w -> entryPath.equals(w.getEntryPath())),
                        "no withheld reason for " + entryPath);
            } else {
                byte[] data = entries.get(entryPath);
                assertNotNull(data, "section entry missing from zip: " + entryPath);
                assertEquals(data.length, section.get("bytes").asLong(), entryPath);
                assertEquals(DiagnosticsReportBuilder.sha256Hex(data), section.get("sha256").asText(), entryPath);
                assertEquals(0, section.get("withheldCount").asInt());
                if (preview.getProfile() != DiagnosticsProfile.DETAIL) {
                    assertFalse(sectionId.startsWith("unclassified:"),
                            "unclassified entry included in " + preview.getProfile() + ": " + entryPath);
                }
            }
        }
        assertTrue(readmeSection, "README section missing");
        for (String entryName : entries.keySet()) {
            if (DiagnosticsReportBuilder.MANIFEST_ENTRY.equals(entryName)) {
                continue;
            }
            assertTrue(sectionPaths.contains(entryName), "unregistered zip entry " + entryName);
        }
        assertEquals(withheldSectionPaths.size(), preview.getManifest().getWithheld().size());
        for (WithheldEntry withheld : preview.getManifest().getWithheld()) {
            assertTrue(sectionPaths.contains(withheld.getEntryPath()), withheld.getEntryPath());
            assertTrue(withheldSectionPaths.contains(withheld.getEntryPath()), withheld.getEntryPath());
            assertFalse(entries.containsKey(withheld.getEntryPath()));
            assertNotEquals(SectionPlanner.REASON_VERIFICATION_FAILED, withheld.getReason(),
                    "clean fixture must not trigger verification_failed: " + withheld.getEntryPath());
        }
        assertEquals(preview.getManifest().getSections().size(), sections.size());
        assertEquals(preview.getManifest().getWithheld().size(), root.get("withheld").size());
        assertFalse(manifestJson.contains("EBMARK-"));
        assertFalse(text(entries.get(DiagnosticsReportBuilder.README_ENTRY)).contains("EBMARK-"));
        return root;
    }

    private static SectionStatus section(PreviewResponse preview, String entryPath) {
        return preview.getManifest().getSections().stream()
                .filter(s -> entryPath.equals(s.getEntryPath()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing section " + entryPath));
    }

    private static void assertStatus(PreviewResponse preview, String entryPath, SectionStatus.Status expected) {
        assertEquals(expected, section(preview, entryPath).getStatus(), entryPath);
    }

    private static void assertWithheld(Map<String, byte[]> entries, DiagnosticsManifest manifest,
                                       String relativePath, String expectedReason) {
        String entryPath = PREFIX + relativePath;
        WithheldEntry withheld = manifest.getWithheld().stream()
                .filter(w -> entryPath.equals(w.getEntryPath()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing withheld entry " + entryPath));
        assertEquals(expectedReason, withheld.getReason(), entryPath);
        SectionStatus status = manifest.getSections().stream()
                .filter(s -> entryPath.equals(s.getEntryPath()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing section " + entryPath));
        assertEquals(SectionStatus.Status.WITHHELD, status.getStatus(), entryPath);
        assertEquals(0, status.getBytes(), entryPath);
        assertNull(status.getSha256(), entryPath);
        assertTrue(status.getRedactions().isEmpty(), entryPath);
        assertFalse(entries.containsKey(entryPath), entryPath);
    }

    private static Map<String, byte[]> readZip(byte[] report) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Path zipFile = Files.createTempFile("p4-scan-check", ".zip");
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

    private static String text(byte[] bytes) {
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }
}
