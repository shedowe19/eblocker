/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.eblocker.server.common.blocker.Category;
import org.eblocker.server.common.blocker.ExternalDefinition;
import org.eblocker.server.common.blocker.Format;
import org.eblocker.server.common.blocker.Type;
import org.eblocker.server.common.blocker.UpdateInterval;
import org.eblocker.server.common.blocker.UpdateStatus;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.events.Events;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.common.util.FileUtils;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.JsonWebToken;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.service.diagnostics.DiagnosticsJobState;
import org.eblocker.server.http.service.diagnostics.DiagnosticsManifest;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportBuilder;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportStatus;
import org.eblocker.server.http.service.diagnostics.PreviewResponse;
import org.eblocker.server.http.service.diagnostics.PreviewSnippet;
import org.eblocker.server.http.service.diagnostics.SectionPlanner;
import org.eblocker.server.http.service.diagnostics.SectionStatus;
import org.eblocker.server.http.service.diagnostics.WithheldEntry;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class DiagnosticsReportServiceTest {
    private static final String REPORT_FILE = "eblocker-diagnostics-report.zip";
    private static final String REPORT_CREATE_SCRIPT = "generate_report";
    private static final String SYSTEM_TOKEN = "---UNIT-TEST-TOKEN---";
    private static final String LOG_CONTENT = "This is the log file";
    private static final String CLIENT_IP = "10.11.12.13";

    private static final String RAW_STATUS_CONTENT = "Automated eBlocker diagnostics report\n"
            + "Date: 2026-12-31\n"
            + "Created by: 10.11.12.13\n"
            + "Gateway: 10.11.12.1\n"
            + "Device: EBMARK-Device-Laptop-Alice\n"
            + "Address: 203.0.113.17\n"
            + "password=EBMARK-PASSWORD-9f3a\n"
            + "Authorization: Bearer EBMARK-BEARER-TOKEN\n"
            + "jwt: eyJhbGciOiJIUzI1NiJ9.EBMARKJWT.c2lnbmF0dXJl\n"
            + "-----BEGIN RSA PRIVATE KEY-----\n"
            + "EBMARK-PRIVATE-KEY-MATERIAL\n"
            + "-----END RSA PRIVATE KEY-----\n"
            + "system token: " + SYSTEM_TOKEN + "\n"
            + "RAW-STATUS-LINE\n";

    private static final String[] RAW_MARKERS = {
            "EBMARK-Device-Laptop-Alice", "EBMARK-DEV-001", "203.0.113.17",
            "EBMARK-List-Name", "EBMARK-list-source.example", "EBMARK-DNS", "EBMARK-DNS-RAW",
            "RAW-STATUS-LINE", "RAW-JOURNAL-LINE", "RAW-APT-RAW", "RAW-APT-TERM-RAW",
            "RAW-SYSSTAT-RAW", "RAW-UNKNOWN-MARKER-42", "EBMARK-KEY-FILE-MATERIAL",
            "EBMARK-ONLY-PEM-MATERIAL", "RAW-ERROR-LINE", "RAW-WARN-LINE"
    };

    private static final String[] SECRET_VALUES = {
            "EBMARK-PASSWORD-9f3a", "EBMARK-BEARER-TOKEN", "EBMARKJWT",
            "EBMARK-PRIVATE-KEY-MATERIAL", "EBMARK-JOURNAL-TOKEN", SYSTEM_TOKEN,
            "EBMARK-KEY-FILE-MATERIAL", "EBMARK-ONLY-PEM-MATERIAL"
    };

    private Path systemLogPath;
    private ScheduledExecutorService executorService;
    private ScriptRunner scriptRunner;
    private JsonWebTokenHandler tokenHandler;
    private DiagnosticsReportService reportService;
    private Path tmpDir;
    private EventService eventService;
    private DataSource dataSource;
    private MutableClock clock;

    @BeforeEach
    public void setUp() throws IOException {
        systemLogPath = Files.createTempFile("eblocker-system", ".log");
        Files.writeString(systemLogPath, LOG_CONTENT, StandardCharsets.UTF_8);

        executorService = Mockito.mock(ScheduledExecutorService.class);
        scriptRunner = Mockito.mock(ScriptRunner.class);

        tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        Mockito.when(tokenHandler.generateSystemToken())
                .thenReturn(new JsonWebToken(SYSTEM_TOKEN, AppContext.SYSTEM, Long.MAX_VALUE, false));

        tmpDir = Files.createTempDirectory(null);
        clock = new MutableClock(Instant.parse("2026-12-31T12:00:00.123456789Z"));

        eventService = Mockito.mock(EventService.class);
        Mockito.when(eventService.getEvents()).thenReturn(List.of(Events.serverIcapServerStarted()));

        dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.getAll(ExternalDefinition.class)).thenReturn(List.of());
        reportService = new DiagnosticsReportService(REPORT_FILE, REPORT_CREATE_SCRIPT, executorService,
                scriptRunner, tokenHandler, tmpDir.toString(), systemLogPath.toString(), eventService,
                dataSource, clock);
    }

    @AfterEach
    public void tearDown() throws IOException {
        Files.deleteIfExists(systemLogPath);
        if (Files.exists(tmpDir)) {
            FileUtils.deleteDirectory(tmpDir);
        }
    }

    @Test
    public void customListDiagnosticsIdentifyUnsafeLinesWithoutExportingListContent() throws IOException {
        Path listFile = tmpDir.resolve("test-list.txt");
        Files.writeString(listFile, "! title\n\n*\n*$document\n||example.com^\n");
        ExternalDefinition definition = new ExternalDefinition(1013, "Test list", "", Category.ADS,
                Type.PATTERN, 1002, Format.EASYLIST, "https://example.com/private/list.txt",
                UpdateInterval.DAILY, UpdateStatus.READY, null, listFile.toString(), true, "blacklist");
        Mockito.when(dataSource.getAll(ExternalDefinition.class)).thenReturn(List.of(definition));

        Map<String, byte[]> entries = runAndDownload(DiagnosticsProfile.DETAIL);
        String diagnostic = text(entries.get(DiagnosticsReportService.CUSTOM_LISTS_ENTRY));
        Assertions.assertTrue(diagnostic.contains("1013\tTest list\tPATTERN\tADS\tEASYLIST\ttrue\tREADY"));
        Assertions.assertTrue(diagnostic.contains("\texample.com\t"));
        Assertions.assertTrue(diagnostic.contains("\t5\t1\t3\t0\t0\t2\tUNIVERSAL_RULE\t\n"));
        Assertions.assertFalse(diagnostic.contains("private/list.txt"));
        Assertions.assertFalse(diagnostic.contains("||example.com^"));
    }

    @Test
    public void missingCustomListDoesNotBreakWholeReport() throws IOException {
        ExternalDefinition definition = new ExternalDefinition(1013, "Missing list", "", Category.ADS,
                Type.PATTERN, 1002, Format.EASYLIST, "https://example.com/private/list.txt",
                UpdateInterval.DAILY, UpdateStatus.READY, null, tmpDir.resolve("missing.txt").toString(), true, "blacklist");
        Mockito.when(dataSource.getAll(ExternalDefinition.class)).thenReturn(List.of(definition));

        Map<String, byte[]> entries = runAndDownload(DiagnosticsProfile.DETAIL);
        String diagnostic = text(entries.get(DiagnosticsReportService.CUSTOM_LISTS_ENTRY));
        Assertions.assertTrue(diagnostic.contains("INSPECTION_FAILED\tNoSuchFileException"));
    }

    @Test
    public void commentOnlyListIsReportedAsHavingNoRules() throws IOException {
        Path listFile = tmpDir.resolve("comments-only.txt");
        Files.writeString(listFile, "! title\n# metadata\n\n");
        ExternalDefinition definition = new ExternalDefinition(1013, "uBlock Annoyances", "", Category.TRACKER,
                Type.PATTERN, 1002, Format.EASYLIST, "https://example.com/list.txt",
                UpdateInterval.DAILY, UpdateStatus.READY, null, listFile.toString(), true, "blacklist");
        Mockito.when(dataSource.getAll(ExternalDefinition.class)).thenReturn(List.of(definition));

        Map<String, byte[]> entries = runAndDownload(DiagnosticsProfile.DETAIL);
        String diagnostic = text(entries.get(DiagnosticsReportService.CUSTOM_LISTS_ENTRY));
        Assertions.assertTrue(diagnostic.contains("1013\tuBlock Annoyances"));
        Assertions.assertTrue(diagnostic.contains("\t3\t1\t0\t0\t0\t0\tNO_RULES\t"));
    }

    @Test
    public void adblockFileInDomainModeIsReportedAsFormatMismatch() throws IOException {
        Path listFile = tmpDir.resolve("adblock-as-domains.txt");
        StringBuilder content = new StringBuilder("[Adblock Plus]\n! Syntax: AdBlock\n");
        for (int i = 0; i < 12; i++) content.append("||example").append(i).append(".com^\n");
        Files.writeString(listFile, content.toString());
        ExternalDefinition definition = new ExternalDefinition(1001, "Wrong format", "", Category.MALWARE,
                Type.DOMAIN, 1002, Format.DOMAINS, "https://example.com/adblock.txt",
                UpdateInterval.DAILY, UpdateStatus.READY, null, listFile.toString(), true, "blacklist");
        Mockito.when(dataSource.getAll(ExternalDefinition.class)).thenReturn(List.of(definition));

        Map<String, byte[]> entries = runAndDownload(DiagnosticsProfile.DETAIL);
        String diagnostic = text(entries.get(DiagnosticsReportService.CUSTOM_LISTS_ENTRY));
        Assertions.assertTrue(diagnostic.contains("1001\tWrong format\tDOMAIN\tMALWARE\tDOMAINS"));
        Assertions.assertTrue(diagnostic.contains("\t12\t12\t0\t0\tFORMAT_MISMATCH\t"));
    }

    @Test
    public void testReportGenerationDetailIncludedRawEntriesAndManifest() throws Exception {
        DiagnosticsReportStatus idle = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.NOT_STARTED, idle.getState());
        Assertions.assertNull(idle.getJobId());
        Assertions.assertThrows(NotFoundException.class, () -> reportService.getPreview());
        Assertions.assertThrows(NotFoundException.class, () -> reportService.downloadReport("anything"));

        Runnable runnable = startAndCapture(DiagnosticsProfile.DETAIL);
        DiagnosticsReportStatus running = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.RUNNING, running.getState());
        Assertions.assertEquals(DiagnosticsProfile.DETAIL, running.getProfile());
        Assertions.assertNotNull(running.getJobId());
        Assertions.assertTrue(running.getJobId().matches("[A-Za-z0-9_-]{32,}"), running.getJobId());
        Assertions.assertThrows(ConflictException.class, () -> reportService.getPreview());
        Assertions.assertThrows(ConflictException.class, () -> reportService.downloadReport(running.getJobId()));

        String statusLogContent = "The status log content";
        String otherLogContent = "Other log content";
        Mockito.when(scriptRunner.runScript(Mockito.eq(REPORT_CREATE_SCRIPT), Mockito.anyString(),
                Mockito.eq(SYSTEM_TOKEN), Mockito.eq(CLIENT_IP))).thenAnswer(invocationOnMock -> {
            Path scriptOutputDir = Paths.get((String) invocationOnMock.getArgument(1));
            Files.writeString(scriptOutputDir.resolve("eblocker-status.log"), statusLogContent);
            Path subdir = scriptOutputDir.resolve("apt");
            Files.createDirectory(subdir);
            Files.writeString(subdir.resolve("history.log"), otherLogContent);
            return 0;
        });

        runnable.run();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, reportService.getStatus().getState());

        PreviewResponse preview = reportService.getPreview();
        Assertions.assertEquals("2026-12-31T12:00:00.123456789Z", preview.getManifest().getGeneratedAt());
        Assertions.assertEquals("DETAIL", preview.getProfile().name());
        Assertions.assertEquals("FULL", preview.getManifest().getScope().name());
        Assertions.assertEquals("NONE", preview.getManifest().getAnonymization().name());

        String jobId = reportService.getStatus().getJobId();
        Assertions.assertThrows(NotFoundException.class, () -> reportService.downloadReport("wrong-job"));
        byte[] report = reportService.downloadReport(jobId);
        Map<String, byte[]> entries = readZip(report);

        Assertions.assertTrue(text(entries.get(DiagnosticsReportBuilder.MANIFEST_ENTRY))
                .contains("\"generatedAt\":\"2026-12-31T12:00:00.123456789Z\""));
        Assertions.assertEquals(8, entries.size());
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.CUSTOM_LISTS_ENTRY)).contains("blank_lines"));
        Assertions.assertNull(entries.get(DiagnosticsReportService.PREFIX));
        Assertions.assertEquals(LOG_CONTENT, text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY)));
        Assertions.assertEquals(statusLogContent, text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log")));
        Assertions.assertEquals(otherLogContent, text(entries.get(DiagnosticsReportService.PREFIX + "apt/history.log")));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.NETTY_POOL_ENTRY)).contains("heap arena(s):"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.EVENTS_LOG_ENTRY)).contains("ICAP_SERVER_STARTED"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportBuilder.README_ENTRY)).contains("SecretGuard"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportBuilder.MANIFEST_ENTRY)).contains("\"schemaVersion\":2"));

        assertArchiveIntegrity(entries, preview);
        assertSnippetsSafe(preview);
        Assertions.assertFalse(serializePreview(preview).contains(statusLogContent));
        Assertions.assertFalse(serializePreview(preview).contains(otherLogContent));

        // download is one-time and deletes the artifact/job directory
        Assertions.assertThrows(NotFoundException.class, () -> reportService.getPreview());
        Assertions.assertThrows(NotFoundException.class, () -> reportService.downloadReport(jobId));
        Assertions.assertTrue(listDiagnosticDirs().isEmpty());
        Assertions.assertFalse(Files.exists(tmpDir.resolve("diag-raw-")));
    }

    @Test
    public void supportProfileRedactsInjectedOsHostnameFromSyslogLogs() throws Exception {
        String osHostname = "fixture-os-host";
        DiagnosticsReportService serviceWithHost = new DiagnosticsReportService(REPORT_FILE, REPORT_CREATE_SCRIPT,
                executorService, scriptRunner, tokenHandler, tmpDir.toString(), systemLogPath.toString(),
                eventService, dataSource, clock, () -> osHostname);
        Mockito.when(scriptRunner.runScript(Mockito.eq(REPORT_CREATE_SCRIPT), Mockito.anyString(),
                Mockito.eq(SYSTEM_TOKEN), Mockito.eq(CLIENT_IP))).thenAnswer(invocation -> {
            Path dir = Paths.get((String) invocation.getArgument(1));
            Files.writeString(dir.resolve("dns-service-errors.log"),
                    "2026-12-31T12:00:00.123Z fixture-os-host eblocker-coredns[57132]: [ERROR] lookup 203.0.113.17\n"
                            + "2026-12-31T12:00:01.987654321Z fixture-os-host eblocker-coredns[57132]: "
                            + "[ERROR] timeout 198.51.100.23\n",
                    StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("journal_catalog.log"),
                    "Dec 31 12:00:02 fixture-os-host systemd[1]: message\n", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("eblocker-status.log"),
                    "Created by: 192.0.2.250\nunit eblocker-icap.service running\n", StandardCharsets.UTF_8);
            return 0;
        });
        Mockito.clearInvocations(executorService);
        serviceWithHost.startGeneration(CLIENT_IP, DiagnosticsProfile.SUPPORT);
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
        Mockito.verify(executorService).execute(captor.capture());
        captor.getValue().run();
        DiagnosticsReportStatus status = serviceWithHost.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, status.getState());
        PreviewResponse preview = serviceWithHost.getPreview();
        byte[] archive = serviceWithHost.downloadReport(status.getJobId());
        Map<String, byte[]> entries = readZip(archive);
        java.util.regex.Pattern standalone = java.util.regex.Pattern.compile(
                "(?<![A-Za-z0-9_-])" + java.util.regex.Pattern.quote(osHostname) + "(?![A-Za-z0-9_-])");
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String text = text(entry.getValue());
            Assertions.assertFalse(standalone.matcher(text).find(), entry.getKey() + " leaked OS hostname");
        }
        String dnsErrors = text(entries.get(DiagnosticsReportService.PREFIX + "dns-service-errors.log"));
        Assertions.assertNotNull(dnsErrors);
        Assertions.assertTrue(dnsErrors.matches("(?s).*host-\\d+ eblocker-coredns\\[57132\\]:.*"), dnsErrors);
        Assertions.assertFalse(standalone.matcher(dnsErrors).find());
        Assertions.assertTrue(preview.getManifest().getRedactionCounts().get("host") >= 3);
        Assertions.assertEquals(0, preview.getManifest().getWithheld().stream()
                .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason())).count());
        String previewJson = new String(JsonHttpSerializer.standard().serialize(preview), StandardCharsets.UTF_8);
        Assertions.assertFalse(standalone.matcher(previewJson).find(), previewJson);
    }

    @Test
    public void testSystemLogNotFound() throws IOException {
        Files.delete(systemLogPath);
        Runnable runnable = startAndCapture(DiagnosticsProfile.DETAIL);
        runnable.run();

        DiagnosticsReportStatus status = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, status.getState());
        Map<String, byte[]> entries = readZip(reportService.downloadReport(status.getJobId()));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY))
                .contains("java.nio.file.NoSuchFileException"));
        Assertions.assertFalse(text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY)).contains(systemLogPath.toString()));
    }

    @Test
    public void testScriptFailure() throws Exception {
        Runnable runnable = startAndCapture(DiagnosticsProfile.DETAIL);
        Mockito.when(scriptRunner.runScript(Mockito.eq(REPORT_CREATE_SCRIPT), Mockito.anyString(),
                Mockito.anyString(), Mockito.anyString())).thenThrow(new IOException("boom"));
        runnable.run();

        DiagnosticsReportStatus status = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, status.getState());
        Map<String, byte[]> entries = readZip(reportService.downloadReport(status.getJobId()));
        Assertions.assertEquals(LOG_CONTENT, text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY)));
    }

    @Test
    public void testReportGenerationNoSecondStart() throws IOException {
        Runnable runnable = startAndCapture(DiagnosticsProfile.DETAIL);
        DiagnosticsReportStatus first = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.RUNNING, first.getState());

        Assertions.assertThrows(ConflictException.class,
                () -> reportService.startGeneration(CLIENT_IP, DiagnosticsProfile.DETAIL));
        Mockito.verify(executorService, Mockito.times(1)).execute(Mockito.any(Runnable.class));
        Assertions.assertEquals(first.getJobId(), reportService.getStatus().getJobId());
        runnable.run();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, reportService.getStatus().getState());
    }

    @Test
    public void testReportGenerationFailure() throws IOException {
        Runnable runnable = startAndCapture(DiagnosticsProfile.DETAIL);
        FileUtils.deleteDirectory(tmpDir);
        runnable.run();

        DiagnosticsReportStatus status = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.FAILED, status.getState());
        Assertions.assertEquals("generation_failed", status.getError());
        Assertions.assertNotNull(status.getJobId());
        Assertions.assertThrows(ConflictException.class, () -> reportService.getPreview());
        Assertions.assertThrows(ConflictException.class, () -> reportService.downloadReport(status.getJobId()));
    }

    @Test
    public void shortProfileContainsOnlySafeSummariesAndNoRawContent() throws Exception {
        installFixture();
        PreviewResponse preview = generateAndPreview(DiagnosticsProfile.SHORT);
        byte[] archive = downloadCurrent();
        Map<String, byte[]> entries = readZip(archive);

        Assertions.assertEquals(DiagnosticsProfile.SHORT, preview.getProfile());
        Assertions.assertEquals("MINIMAL", preview.getManifest().getScope().name());
        Assertions.assertEquals("AGGREGATE", preview.getManifest().getAnonymization().name());
        Assertions.assertEquals(entries.size(), preview.getFileCount());
        Assertions.assertEquals(archive.length, preview.getSizeBytes());

        Set<String> names = entries.keySet();
        Assertions.assertTrue(names.contains(DiagnosticsReportBuilder.README_ENTRY));
        Assertions.assertTrue(names.contains(DiagnosticsReportBuilder.MANIFEST_ENTRY));
        Assertions.assertTrue(names.contains(DiagnosticsReportService.PREFIX + "network-packet-info.log"));
        Assertions.assertTrue(names.contains(DiagnosticsReportService.NETTY_POOL_ENTRY));
        Assertions.assertTrue(names.contains(DiagnosticsReportService.PREFIX + "devices.json"));
        Assertions.assertTrue(names.contains(DiagnosticsReportService.PREFIX + "iptables.txt"));
        Assertions.assertTrue(names.contains(DiagnosticsReportService.PREFIX + "custom-list-diagnostics.tsv"));
        Assertions.assertTrue(names.contains(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        Assertions.assertTrue(names.contains(DiagnosticsReportService.PREFIX + "dns-settings.json"));
        Assertions.assertTrue(names.contains(DiagnosticsReportService.SYSTEM_LOG_ENTRY));
        Assertions.assertFalse(names.contains(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        Assertions.assertFalse(names.contains(DiagnosticsReportService.PREFIX + "last.txt"));
        Assertions.assertFalse(names.contains(DiagnosticsReportService.PREFIX + "apt/history.log"));
        Assertions.assertFalse(names.contains(DiagnosticsReportService.PREFIX + "apt/term.log"));
        Assertions.assertFalse(names.contains(DiagnosticsReportService.PREFIX + "sysstat/sa01"));
        Assertions.assertFalse(names.contains(DiagnosticsReportService.PREFIX + "unknown.bin"));
        Assertions.assertFalse(names.contains(DiagnosticsReportService.PREFIX + "private.key"));
        Assertions.assertFalse(names.contains(DiagnosticsReportService.PREFIX + "only-pem.log"));

        assertNoForbiddenInArchive(entries, RAW_MARKERS);
        assertNoForbiddenInArchive(entries, SECRET_VALUES);
        Assertions.assertFalse(anyEntryContains(entries, "EBMARK-"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "devices.json"))
                .contains("total: 1"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "devices.json"))
                .contains("online: 1"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "custom-list-diagnostics.tsv"))
                .contains("UNIVERSAL_RULE\t1"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "iptables.txt"))
                .contains("rules: 1"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"))
                .contains("date: 2026-12-31"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"))
                .contains("raw_content: withheld"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "dns-settings.json"))
                .contains("resolvers: 1"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY))
                .contains("error_lines: 1"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.SYSTEM_LOG_ENTRY))
                .contains("warn_lines: 1"));

        assertStatus(preview, DiagnosticsReportService.PREFIX + "eblocker-status.log",
                SectionStatus.Status.SUMMARY);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "devices.json", SectionStatus.Status.SUMMARY);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "dns-settings.json", SectionStatus.Status.SUMMARY);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "journal_catalog.log",
                SectionStatus.Status.WITHHELD);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "network-packet-info.log",
                SectionStatus.Status.INCLUDED);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "sysstat/sa01", SectionStatus.Status.WITHHELD);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "unknown.bin", SectionStatus.Status.WITHHELD);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "private.key", SectionStatus.Status.WITHHELD);
        assertWithheldReason(preview, "eblocker-diagnostics-report/journal_catalog.log",
                SectionPlanner.REASON_WITHHELD);
        assertWithheldReason(preview, "eblocker-diagnostics-report/sysstat/sa01",
                SectionPlanner.REASON_WITHHELD);
        assertWithheldReason(preview, "eblocker-diagnostics-report/unknown.bin",
                SectionPlanner.REASON_UNCLASSIFIED);
        assertWithheldReason(preview, "eblocker-diagnostics-report/private.key",
                SectionPlanner.REASON_KEY_MATERIAL);
        assertWithheldReason(preview, "eblocker-diagnostics-report/only-pem.log",
                SectionPlanner.REASON_KEY_MATERIAL);
        Assertions.assertFalse(preview.getManifest().getWithheld().stream()
                .anyMatch(w -> SectionPlanner.REASON_PENDING_REDACTION.equals(w.getReason())));

        Assertions.assertTrue(preview.getManifest().getRedactionCounts().get("secrets") > 0);
        Assertions.assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("Withheld entries")));
        Assertions.assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("SecretGuard")));

        assertArchiveIntegrity(entries, preview);
        assertSnippetsSafe(preview, concat(RAW_MARKERS, SECRET_VALUES));
        assertNoForbiddenInJson(preview, concat(RAW_MARKERS, SECRET_VALUES));
        assertNoMarkerEverywhere(entries, archive, preview, "EBMARK-");
        Assertions.assertTrue(text(entries.get(DiagnosticsReportBuilder.README_ENTRY)).contains("SHORT"));
    }

    @Test
    public void supportProfileRedactsSensitiveDataAndWithholdsTheRest() throws Exception {
        installFixture();
        PreviewResponse preview = generateAndPreview(DiagnosticsProfile.SUPPORT);
        byte[] archive = downloadCurrent();
        Map<String, byte[]> entries = readZip(archive);
        Assertions.assertEquals(archive.length, preview.getSizeBytes());
        Assertions.assertEquals(entries.size(), preview.getFileCount());

        Assertions.assertEquals(DiagnosticsProfile.SUPPORT, preview.getProfile());
        Assertions.assertEquals("EXTENDED", preview.getManifest().getScope().name());
        Assertions.assertEquals("PSEUDONYMIZE", preview.getManifest().getAnonymization().name());
        Assertions.assertEquals(15, entries.size());
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportBuilder.README_ENTRY));
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportBuilder.MANIFEST_ENTRY));
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportService.PREFIX + "network-packet-info.log"));
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportService.NETTY_POOL_ENTRY));
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportService.PREFIX + "devices.json"));
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportService.PREFIX + "iptables.txt"));
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportService.PREFIX + "journal_catalog.log"));
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportService.SYSTEM_LOG_ENTRY));
        Assertions.assertTrue(entries.containsKey(DiagnosticsReportService.PREFIX + "apt/history.log"));
        Assertions.assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "sysstat/sa01"));
        Assertions.assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "unknown.bin"));
        Assertions.assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "private.key"));
        Assertions.assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "only-pem.log"));

        // No EBMARK marker and no secret survives anywhere (archive entries, raw ZIP bytes,
        // manifest, README, preview JSON). Non-sensitive raw log lines remain redacted-safe.
        assertNoForbiddenInArchive(entries, SECRET_VALUES);
        assertNoMarkerEverywhere(entries, archive, preview, "EBMARK-");
        assertNoForbiddenInArchive(entries, new String[]{"EBMARK-Device-Laptop-Alice", "EBMARK-DEV-001",
                "203.0.113.17", "EBMARK-List-Name", "EBMARK-list-source.example", "EBMARK-DNS", "EBMARK-DNS-RAW",
                "EBMARK-JOURNAL-TOKEN", CLIENT_IP});
        Assertions.assertFalse(anyEntryContains(entries, "203.0.113.17"));
        Assertions.assertFalse(anyEntryContains(entries, CLIENT_IP));

        String status = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        Assertions.assertTrue(status.contains("Created by: client-1"), status);
        Assertions.assertTrue(status.contains("Gateway: gw-1"), status);
        Assertions.assertTrue(status.contains("RAW-STATUS-LINE"), status);
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "devices.json"))
                .contains("\"name\":\"device-1\""), text(entries.get(DiagnosticsReportService.PREFIX + "devices.json")));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "devices.json"))
                .contains("net-"), text(entries.get(DiagnosticsReportService.PREFIX + "devices.json")));

        assertStatus(preview, DiagnosticsReportService.PREFIX + "eblocker-status.log",
                SectionStatus.Status.REDACTED);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "devices.json", SectionStatus.Status.REDACTED);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "iptables.txt", SectionStatus.Status.REDACTED);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "journal_catalog.log",
                SectionStatus.Status.REDACTED);
        assertStatus(preview, DiagnosticsReportService.SYSTEM_LOG_ENTRY, SectionStatus.Status.REDACTED);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "network-packet-info.log",
                SectionStatus.Status.INCLUDED);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "sysstat/sa01", SectionStatus.Status.WITHHELD);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "unknown.bin", SectionStatus.Status.WITHHELD);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "private.key", SectionStatus.Status.WITHHELD);
        assertWithheldReason(preview, "eblocker-diagnostics-report/sysstat/sa01",
                SectionPlanner.REASON_WITHHELD);
        assertWithheldReason(preview, "eblocker-diagnostics-report/unknown.bin",
                SectionPlanner.REASON_UNCLASSIFIED);
        assertWithheldReason(preview, "eblocker-diagnostics-report/private.key",
                SectionPlanner.REASON_KEY_MATERIAL);

        Assertions.assertTrue(preview.getManifest().getRedactionCounts().get("secrets") > 0);
        Assertions.assertTrue(preview.getManifest().getRedactionCounts().get("ipv4") > 0);
        Assertions.assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("500 lines")));
        assertArchiveIntegrity(entries, preview);
        assertSnippetsSafe(preview, concat(RAW_MARKERS, SECRET_VALUES));
        assertNoForbiddenInJson(preview, concat(RAW_MARKERS, SECRET_VALUES));
    }

    @Test
    public void detailProfileAppliesSecretGuardAndMarksUnclassifiedEntries() throws Exception {
        installFixture();
        PreviewResponse preview = generateAndPreview(DiagnosticsProfile.DETAIL);
        byte[] archive = downloadCurrent();
        Map<String, byte[]> entries = readZip(archive);

        Assertions.assertEquals(DiagnosticsProfile.DETAIL, preview.getProfile());
        Assertions.assertEquals("FULL", preview.getManifest().getScope().name());
        Assertions.assertEquals("NONE", preview.getManifest().getAnonymization().name());
        Assertions.assertEquals(entries.size(), preview.getFileCount());
        Assertions.assertEquals(archive.length, preview.getSizeBytes());

        // DETAIL is raw except secrets and key material entries
        String statusLog = text(entries.get(DiagnosticsReportService.PREFIX + "eblocker-status.log"));
        Assertions.assertTrue(statusLog.contains("EBMARK-Device-Laptop-Alice"));
        Assertions.assertTrue(statusLog.contains("203.0.113.17"));
        Assertions.assertTrue(statusLog.contains("RAW-STATUS-LINE"));
        Assertions.assertTrue(statusLog.contains("[excluded-secret]"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "unknown.bin"))
                .contains("RAW-UNKNOWN-MARKER-42"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "devices.json"))
                .contains("EBMARK-Device-Laptop-Alice"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportService.PREFIX + "journal_catalog.log"))
                .contains("RAW-JOURNAL-LINE"));
        Assertions.assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "private.key"));
        Assertions.assertFalse(entries.containsKey(DiagnosticsReportService.PREFIX + "only-pem.log"));

        assertNoForbiddenInArchive(entries, SECRET_VALUES);
        Assertions.assertFalse(anyEntryContains(entries, "BEGIN RSA PRIVATE KEY"));
        Assertions.assertFalse(anyEntryContains(entries, "BEGIN PRIVATE KEY"));

        assertStatus(preview, DiagnosticsReportService.PREFIX + "eblocker-status.log",
                SectionStatus.Status.REDACTED);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "unknown.bin",
                SectionStatus.Status.UNCLASSIFIED);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "private.key", SectionStatus.Status.WITHHELD);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "only-pem.log", SectionStatus.Status.WITHHELD);
        assertStatus(preview, DiagnosticsReportService.PREFIX + "dns-settings.json", SectionStatus.Status.INCLUDED);
        assertWithheldReason(preview, "eblocker-diagnostics-report/private.key",
                SectionPlanner.REASON_KEY_MATERIAL);
        assertWithheldReason(preview, "eblocker-diagnostics-report/only-pem.log",
                SectionPlanner.REASON_KEY_MATERIAL);

        Assertions.assertTrue(preview.getManifest().getRedactionCounts().get("secrets") >= 4);
        Assertions.assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("DETAIL")));
        Assertions.assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("raw local")));
        Assertions.assertTrue(preview.getWarnings().stream().anyMatch(w -> w.contains("SecretGuard")));

        assertArchiveIntegrity(entries, preview);
        // Preview snippets never contain raw content, not even in DETAIL
        assertSnippetsSafe(preview, concat(RAW_MARKERS, SECRET_VALUES));
        assertNoForbiddenInJson(preview, concat(RAW_MARKERS, SECRET_VALUES));
        Assertions.assertFalse(serializePreview(preview).contains("EBMARK-"));
        Assertions.assertFalse(text(entries.get(DiagnosticsReportBuilder.MANIFEST_ENTRY)).contains("EBMARK-"));
        Assertions.assertFalse(text(entries.get(DiagnosticsReportBuilder.README_ENTRY)).contains("EBMARK-"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportBuilder.README_ENTRY)).contains("DETAIL"));
        Assertions.assertTrue(text(entries.get(DiagnosticsReportBuilder.README_ENTRY)).contains("WARNING"));
    }

    @Test
    public void jobLifecycleHandlesConflictCancelExpiryAndOneTimeDownload() throws Exception {
        // cancel while running
        Runnable cancelledRunnable = startAndCapture(DiagnosticsProfile.SHORT);
        DiagnosticsReportStatus running = reportService.getStatus();
        Assertions.assertThrows(ConflictException.class,
                () -> reportService.startGeneration(CLIENT_IP, DiagnosticsProfile.DETAIL));
        reportService.cancel();
        DiagnosticsReportStatus cancelled = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.CANCELLED, cancelled.getState());
        Assertions.assertThrows(ConflictException.class, () -> reportService.getPreview());
        Assertions.assertThrows(ConflictException.class, () -> reportService.downloadReport(running.getJobId()));
        cancelledRunnable.run();
        Assertions.assertEquals(DiagnosticsJobState.CANCELLED, reportService.getStatus().getState());
        Assertions.assertTrue(listDiagnosticDirs().isEmpty());

        // new start after cancel, expiry after 15 minutes with injectable clock
        Runnable runnable = startAndCapture(DiagnosticsProfile.SHORT);
        DiagnosticsReportStatus second = reportService.getStatus();
        Assertions.assertNotEquals(running.getJobId(), second.getJobId());
        runnable.run();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, reportService.getStatus().getState());
        Assertions.assertTrue(listDiagnosticDirs().size() == 1);
        clock.advance(Duration.ofMinutes(14));
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, reportService.getStatus().getState());
        Assertions.assertNotNull(reportService.getPreview());
        clock.advance(Duration.ofMinutes(1).plusSeconds(1));
        Assertions.assertEquals(DiagnosticsJobState.EXPIRED, reportService.getStatus().getState());
        Assertions.assertThrows(ConflictException.class, () -> reportService.getPreview());
        Assertions.assertThrows(ConflictException.class, () -> reportService.downloadReport(second.getJobId()));
        Assertions.assertTrue(listDiagnosticDirs().isEmpty());

        // one-time download and artifact deletion
        Runnable thirdRunnable = startAndCapture(DiagnosticsProfile.SHORT);
        thirdRunnable.run();
        DiagnosticsReportStatus third = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, third.getState());
        Assertions.assertNotNull(reportService.getPreview());
        Assertions.assertThrows(NotFoundException.class, () -> reportService.downloadReport(null));
        Assertions.assertThrows(NotFoundException.class, () -> reportService.downloadReport(""));
        Assertions.assertThrows(NotFoundException.class, () -> reportService.downloadReport("wrong-job"));
        byte[] report = reportService.downloadReport(third.getJobId());
        Assertions.assertTrue(report.length > 0);
        Assertions.assertTrue(listDiagnosticDirs().isEmpty());
        Assertions.assertThrows(NotFoundException.class, () -> reportService.downloadReport(third.getJobId()));
        Assertions.assertThrows(NotFoundException.class, () -> reportService.getPreview());

        // starting a new job replaces the previous slot and removes its artifact
        Runnable fourthRunnable = startAndCapture(DiagnosticsProfile.DETAIL);
        DiagnosticsReportStatus fourth = reportService.getStatus();
        Assertions.assertNotEquals(third.getJobId(), fourth.getJobId());
        fourthRunnable.run();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, reportService.getStatus().getState());
        Assertions.assertThrows(NotFoundException.class, () -> reportService.downloadReport(third.getJobId()));
        Runnable fifthRunnable = startAndCapture(DiagnosticsProfile.SHORT);
        DiagnosticsReportStatus fifth = reportService.getStatus();
        Assertions.assertNotEquals(fourth.getJobId(), fifth.getJobId());
        Assertions.assertEquals(1, listDiagnosticDirs().size());
        fifthRunnable.run();
        Assertions.assertThrows(NotFoundException.class, () -> reportService.downloadReport(fourth.getJobId()));
    }

    @Test
    public void cancelIfJobOnlyCancelsMatchingJob() throws Exception {
        Runnable runnable = startAndCapture(DiagnosticsProfile.SHORT);
        DiagnosticsReportStatus status = reportService.getStatus();
        Assertions.assertFalse(reportService.cancelIfJob("other-job"));
        Assertions.assertFalse(reportService.cancelIfJob(null));
        Assertions.assertEquals(DiagnosticsJobState.RUNNING, reportService.getStatus().getState());
        Assertions.assertTrue(reportService.cancelIfJob(status.getJobId()));
        Assertions.assertEquals(DiagnosticsJobState.CANCELLED, reportService.getStatus().getState());
        Assertions.assertTrue(reportService.cancelIfJob(status.getJobId()));
        Assertions.assertEquals(DiagnosticsJobState.CANCELLED, reportService.getStatus().getState());
        runnable.run();
        Assertions.assertEquals(DiagnosticsJobState.CANCELLED, reportService.getStatus().getState());
    }

    @Test
    public void cancelDeletesFinishedArtifactAndBlocksPreviewAndDownload() throws Exception {
        Assertions.assertDoesNotThrow(() -> reportService.cancel());
        Runnable runnable = startAndCapture(DiagnosticsProfile.SHORT);
        runnable.run();
        DiagnosticsReportStatus status = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, status.getState());
        Assertions.assertNotNull(reportService.getPreview());
        Assertions.assertEquals(1, listDiagnosticDirs().size());

        reportService.cancel();

        Assertions.assertEquals(DiagnosticsJobState.CANCELLED, reportService.getStatus().getState());
        Assertions.assertTrue(listDiagnosticDirs().isEmpty());
        Assertions.assertThrows(ConflictException.class, () -> reportService.getPreview());
        Assertions.assertThrows(ConflictException.class, () -> reportService.downloadReport(status.getJobId()));
        Assertions.assertDoesNotThrow(() -> reportService.cancel());
    }

    @Test
    public void temporaryDirectoriesAndArtifactUseRestrictivePermissions() throws Exception {
        installFixture();
        Runnable runnable = startAndCapture(DiagnosticsProfile.SHORT);
        runnable.run();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, reportService.getStatus().getState());

        List<Path> jobDirs = listDiagnosticDirs();
        Assertions.assertEquals(1, jobDirs.size());
        Path jobDir = jobDirs.get(0);
        Assertions.assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(jobDir)));
        Path artifact = jobDir.resolve(REPORT_FILE);
        Assertions.assertTrue(Files.isRegularFile(artifact));
        Assertions.assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(artifact)));
    }

    @Test
    public void noOutboundNetworkConnectionsDuringGeneration() throws Exception {
        installFixture();
        try (MockedConstruction<Socket> sockets = Mockito.mockConstruction(Socket.class)) {
            Runnable runnable = startAndCapture(DiagnosticsProfile.SHORT);
            runnable.run();
            Assertions.assertEquals(DiagnosticsJobState.FINISHED, reportService.getStatus().getState());
            Assertions.assertTrue(sockets.constructed().isEmpty());
        }
    }

    @Test
    public void serviceLogsContainNoRawContentClientIpOrSecrets() throws Exception {
        installFixture();
        CapturingAppender appender = new CapturingAppender();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        org.apache.logging.log4j.core.Logger root = context.getRootLogger();
        appender.start();
        root.addAppender(appender);
        try {
            for (DiagnosticsProfile profile : new DiagnosticsProfile[]{DiagnosticsProfile.SHORT,
                    DiagnosticsProfile.SUPPORT}) {
                Runnable runnable = startAndCapture(profile);
                runnable.run();
                DiagnosticsReportStatus status = reportService.getStatus();
                Assertions.assertEquals(DiagnosticsJobState.FINISHED, status.getState());
                reportService.downloadReport(status.getJobId());
                reportService.cancel();
            }
        } finally {
            root.removeAppender(appender);
            appender.stop();
        }
        String allLogs = String.join("\n", appender.messages);
        Assertions.assertTrue(appender.messages.stream().anyMatch(m -> m.contains("profile=SHORT")));
        for (String forbidden : concat(concat(RAW_MARKERS, SECRET_VALUES), new String[]{CLIENT_IP})) {
            Assertions.assertFalse(allLogs.contains(forbidden), "log leaked " + forbidden + "\n" + allLogs);
        }
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<String> messages = Collections.synchronizedList(new ArrayList<>());

        private CapturingAppender() {
            super("test-capture", null, null, true, null);
        }

        @Override
        public void append(LogEvent event) {
            messages.add(event.getMessage().getFormattedMessage());
        }
    }

    private void installFixture() throws Exception {
        Files.writeString(systemLogPath, "2026-12-31 ERROR EBMARK-System-Log RAW-ERROR-LINE "
                + "password=EBMARK-PASSWORD-9f3a\n"
                + "2026-12-31 WARN Raw warning RAW-WARN-LINE\n"
                + "2026-12-31 INFO normal EBMARK-Device-Laptop-Alice\n", StandardCharsets.UTF_8);

        Path listFile = tmpDir.resolve("fixture-list.txt");
        Files.writeString(listFile, "! title\n*\n*$document\n");
        ExternalDefinition definition = new ExternalDefinition(1013, "EBMARK-List-Name", "", Category.ADS,
                Type.PATTERN, 1002, Format.EASYLIST,
                "https://EBMARK-list-source.example/private/list.txt",
                UpdateInterval.DAILY, UpdateStatus.READY, null, listFile.toString(), true, "blacklist");
        Mockito.when(dataSource.getAll(ExternalDefinition.class)).thenReturn(List.of(definition));

        Mockito.when(scriptRunner.runScript(Mockito.eq(REPORT_CREATE_SCRIPT), Mockito.anyString(),
                Mockito.eq(SYSTEM_TOKEN), Mockito.anyString())).thenAnswer(invocationOnMock -> {
            Path dir = Paths.get((String) invocationOnMock.getArgument(1));
            Files.writeString(dir.resolve("eblocker-status.log"), RAW_STATUS_CONTENT, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("devices.json"),
                    "[{\"id\":\"EBMARK-DEV-001\",\"name\":\"EBMARK-Device-Laptop-Alice\","
                            + "\"enabled\":true,\"paused\":false,\"isOnline\":true,"
                            + "\"ipAddresses\":[\"203.0.113.17\"]}]", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("dns-settings.json"),
                    "{\"resolverConfigs\":[{\"name\":\"EBMARK-DNS\"}],\"raw\":\"EBMARK-DNS-RAW\"}",
                    StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("iptables.txt"),
                    "*filter\n:INPUT ACCEPT [0:0]\n-A INPUT -s 203.0.113.17 -j ACCEPT\nCOMMIT\n",
                    StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("journal_catalog.log"),
                    "Dec 31 host EBMARK-Device-Laptop-Alice 203.0.113.17 RAW-JOURNAL-LINE "
                            + "token=EBMARK-JOURNAL-TOKEN\n", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("filter-service-warnings.log"),
                    "warning line EBMARK-Device-Laptop-Alice\nsecond warning\n", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("network-packet-info.log"),
                    "Ip:\n    1 total packets received\n", StandardCharsets.UTF_8);
            Path apt = Files.createDirectories(dir.resolve("apt"));
            Files.writeString(apt.resolve("history.log"), "Start-Date: 2026-12-31 RAW-APT-RAW\n",
                    StandardCharsets.UTF_8);
            Files.writeString(apt.resolve("term.log"), "RAW-APT-TERM-RAW\n", StandardCharsets.UTF_8);
            Path sysstat = Files.createDirectories(dir.resolve("sysstat"));
            Files.write(sysstat.resolve("sa01"), "RAW-SYSSTAT-RAW".getBytes(StandardCharsets.UTF_8));
            Files.writeString(dir.resolve("unknown.bin"), "RAW-UNKNOWN-MARKER-42\n", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("private.key"),
                    "-----BEGIN PRIVATE KEY-----\nEBMARK-KEY-FILE-MATERIAL\n-----END PRIVATE KEY-----\n",
                    StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("only-pem.log"),
                    "-----BEGIN PRIVATE KEY-----\nEBMARK-ONLY-PEM-MATERIAL\n-----END PRIVATE KEY-----\n",
                    StandardCharsets.UTF_8);
            return 0;
        });
    }

    private Runnable startAndCapture(DiagnosticsProfile profile) throws IOException {
        Mockito.clearInvocations(executorService);
        reportService.startGeneration(CLIENT_IP, profile);
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        Mockito.verify(executorService).execute(runnableCaptor.capture());
        return runnableCaptor.getValue();
    }

    private Map<String, byte[]> runAndDownload(DiagnosticsProfile profile) throws IOException {
        Runnable runnable = startAndCapture(profile);
        runnable.run();
        DiagnosticsReportStatus status = reportService.getStatus();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, status.getState());
        return readZip(reportService.downloadReport(status.getJobId()));
    }

    private PreviewResponse generateAndPreview(DiagnosticsProfile profile) throws IOException {
        Runnable runnable = startAndCapture(profile);
        runnable.run();
        Assertions.assertEquals(DiagnosticsJobState.FINISHED, reportService.getStatus().getState());
        return reportService.getPreview();
    }

    private byte[] downloadCurrent() throws IOException {
        DiagnosticsReportStatus status = reportService.getStatus();
        return reportService.downloadReport(status.getJobId());
    }

    private List<Path> listDiagnosticDirs() throws IOException {
        try (Stream<Path> stream = Files.list(tmpDir)) {
            return stream.filter(p -> {
                String name = p.getFileName().toString();
                return name.startsWith("diag-job-") || name.startsWith("diag-raw-");
            }).collect(Collectors.toList());
        }
    }

    private static String text(byte[] bytes) {
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static String[] concat(String[] a, String[] b) {
        String[] result = new String[a.length + b.length];
        System.arraycopy(a, 0, result, 0, a.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }

    private static String serializePreview(PreviewResponse preview) {
        return new String(JsonHttpSerializer.standard().serialize(preview), StandardCharsets.UTF_8);
    }

    private void assertSnippetsSafe(PreviewResponse preview, String... forbidden) {
        List<PreviewSnippet> snippets = preview.getSnippets();
        Assertions.assertTrue(snippets.size() >= 3 && snippets.size() <= 6, "snippet count " + snippets.size());
        for (PreviewSnippet snippet : snippets) {
            String content = snippet.getContent();
            long lines = content.isEmpty() ? 0 : content.split("\n", -1).length;
            Assertions.assertTrue(lines <= 20, snippet.getId() + " lines " + lines);
            Assertions.assertTrue(content.getBytes(StandardCharsets.UTF_8).length <= 2048,
                    snippet.getId() + " bytes");
            for (String value : forbidden) {
                Assertions.assertFalse(content.contains(value), snippet.getId() + " leaked " + value);
            }
        }
    }

    private void assertNoForbiddenInJson(PreviewResponse preview, String... forbidden) {
        String json = serializePreview(preview);
        for (String value : forbidden) {
            Assertions.assertFalse(json.contains(value), "preview leaked " + value);
        }
    }

    private void assertNoForbiddenInArchive(Map<String, byte[]> entries, String... forbidden) {
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String utf8 = new String(entry.getValue(), StandardCharsets.UTF_8);
            String latin1 = new String(entry.getValue(), StandardCharsets.ISO_8859_1);
            for (String value : forbidden) {
                Assertions.assertFalse(utf8.contains(value) || latin1.contains(value),
                        entry.getKey() + " leaked " + value);
            }
        }
    }

    private boolean anyEntryContains(Map<String, byte[]> entries, String needle) {
        for (byte[] data : entries.values()) {
            if (new String(data, StandardCharsets.ISO_8859_1).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private SectionStatus section(PreviewResponse preview, String entryPath) {
        return preview.getManifest().getSections().stream()
                .filter(s -> entryPath.equals(s.getEntryPath()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing section " + entryPath));
    }

    private void assertStatus(PreviewResponse preview, String entryPath, SectionStatus.Status expected) {
        Assertions.assertEquals(expected, section(preview, entryPath).getStatus(), entryPath);
    }

    private void assertWithheldReason(PreviewResponse preview, String entryPath, String expectedReason) {
        WithheldEntry entry = preview.getManifest().getWithheld().stream()
                .filter(w -> entryPath.equals(w.getEntryPath()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing withheld entry " + entryPath));
        Assertions.assertEquals(expectedReason, entry.getReason(), entryPath);
    }

    private void assertArchiveIntegrity(Map<String, byte[]> entries, PreviewResponse preview) throws Exception {
        byte[] manifestBytes = entries.get(DiagnosticsReportBuilder.MANIFEST_ENTRY);
        Assertions.assertNotNull(manifestBytes);
        String manifestJson = new String(manifestBytes, StandardCharsets.UTF_8);
        JsonNode root = new ObjectMapper().readTree(manifestJson);
        Assertions.assertEquals(DiagnosticsManifest.CURRENT_SCHEMA_VERSION, root.get("schemaVersion").asInt());
        String manifestSha = root.get("manifestSha256").asText();
        String marker = "\"manifestSha256\":\"" + manifestSha + "\"";
        Assertions.assertTrue(manifestJson.contains(marker), "manifestSha256 field not serialized as expected");
        String unsignedJson = manifestJson.replace(marker, "\"manifestSha256\":\"\"");
        Assertions.assertEquals(manifestSha,
                DiagnosticsReportBuilder.sha256Hex(unsignedJson.getBytes(StandardCharsets.UTF_8)));

        Assertions.assertEquals(manifestSha, preview.getManifest().getManifestSha256());
        Assertions.assertEquals(root.get("reportId").asText(), preview.getManifest().getReportId());
        Assertions.assertEquals(root.get("profile").asText(), preview.getProfile().name());

        Set<String> sectionPaths = new java.util.HashSet<>();
        Set<String> describedEntries = new java.util.HashSet<>();
        JsonNode sections = root.get("sections");
        Assertions.assertTrue(sections.isArray());
        for (JsonNode section : sections) {
            String entryPath = section.get("entryPath").asText();
            Assertions.assertTrue(sectionPaths.add(entryPath), "duplicate section " + entryPath);
            String status = section.get("status").asText();
            if ("WITHHELD".equals(status)) {
                Assertions.assertFalse(entries.containsKey(entryPath), "withheld entry present: " + entryPath);
                Assertions.assertEquals(0, section.get("bytes").asLong());
                Assertions.assertTrue(section.get("withheldCount").asInt() >= 1);
                Assertions.assertTrue(preview.getManifest().getWithheld().stream()
                        .anyMatch(w -> entryPath.equals(w.getEntryPath())), "no withheld reason for " + entryPath);
            } else {
                byte[] data = entries.get(entryPath);
                Assertions.assertNotNull(data, "section entry missing from zip: " + entryPath);
                Assertions.assertEquals(data.length, section.get("bytes").asLong(), entryPath);
                Assertions.assertEquals(DiagnosticsReportBuilder.sha256Hex(data),
                        section.get("sha256").asText(), entryPath);
                describedEntries.add(entryPath);
            }
        }
        for (String entryName : entries.keySet()) {
            if (DiagnosticsReportBuilder.MANIFEST_ENTRY.equals(entryName)) {
                continue;
            }
            Assertions.assertTrue(describedEntries.contains(entryName), "unregistered zip entry " + entryName);
        }
        for (WithheldEntry withheld : preview.getManifest().getWithheld()) {
            Assertions.assertTrue(sectionPaths.contains(withheld.getEntryPath()), withheld.getEntryPath());
        }
    }

    private void assertNoMarkerEverywhere(Map<String, byte[]> entries, byte[] archive,
                                          PreviewResponse preview, String marker) {
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String utf8 = new String(entry.getValue(), StandardCharsets.UTF_8);
            String latin1 = new String(entry.getValue(), StandardCharsets.ISO_8859_1);
            Assertions.assertFalse(utf8.contains(marker) || latin1.contains(marker),
                    entry.getKey() + " contains " + marker);
        }
        Assertions.assertFalse(new String(archive, StandardCharsets.ISO_8859_1).contains(marker),
                "raw ZIP bytes contain " + marker);
        Assertions.assertFalse(serializePreview(preview).contains(marker), "preview JSON contains " + marker);
    }

    // Reads a binary zip file from bytes, verifies CRC-32 per entry, returns entry bytes.
    private Map<String, byte[]> readZip(byte[] report) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Path zipFile = Files.createTempFile("diagnostics-check", ".zip");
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
                        Assertions.assertEquals(entry.getCrc(), crc.getValue(), "CRC mismatch for " + entry.getName());
                        entries.put(entry.getName(), data);
                    }
                }
            }
        } finally {
            Files.deleteIfExists(zipFile);
        }
        return entries;
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
