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

import com.google.common.net.InternetDomainName;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import io.netty.buffer.PooledByteBufAllocator;
import org.eblocker.server.common.blocker.ExternalDefinition;
import org.eblocker.server.common.blocker.Format;
import org.eblocker.server.common.blocker.Type;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.common.util.FileUtils;
import org.eblocker.server.http.security.JsonWebToken;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.service.diagnostics.DiagnosticsJobState;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportBuilder;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportStatus;
import org.eblocker.server.http.service.diagnostics.PreviewResponse;
import org.eblocker.server.http.service.diagnostics.SystemHostname;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Singleton
public class DiagnosticsReportService {
    public final static String PREFIX = "eblocker-diagnostics-report/";
    public final static String SYSTEM_LOG_ENTRY = PREFIX + "eblocker-system.log";
    public final static String EVENTS_LOG_ENTRY = PREFIX + "events.log";
    public final static String NETTY_POOL_ENTRY = PREFIX + "netty-pool.txt";
    public final static String CUSTOM_LISTS_ENTRY = PREFIX + "custom-list-diagnostics.tsv";

    static final Duration JOB_EXPIRY = Duration.ofMinutes(15);

    private static final Logger log = LoggerFactory.getLogger(DiagnosticsReportService.class);
    private static final Logger STATUS = LoggerFactory.getLogger("STATUS");

    private final Path tmpDirPath;
    private final String reportFileName;
    private final ScriptRunner scriptRunner;
    private final JsonWebTokenHandler tokenHandler;
    private final String reportCreateScript;
    private final ScheduledExecutorService executorService;
    private final Path systemLog;
    private final EventService eventService;
    private final DataSource dataSource;
    private final Clock clock;
    private final Supplier<String> systemHostnameSupplier;
    private final SecureRandom secureRandom = new SecureRandom();

    private Job currentJob;

    @Inject
    public DiagnosticsReportService(@Named("diagnostics.report.file") String diagnosticsReportFile,
                                    @Named("diagnostics.report.command") String reportCreateScript,
                                    @Named("lowPrioScheduledExecutor") ScheduledExecutorService executorService,
                                    ScriptRunner scriptRunner,
                                    JsonWebTokenHandler tokenHandler,
                                    @Named("tmpDir") String tmpDir,
                                    @Named("diagnostics.logfile.system") String systemLog,
                                    EventService eventService,
                                    DataSource dataSource) {
        this(diagnosticsReportFile, reportCreateScript, executorService, scriptRunner, tokenHandler,
                tmpDir, systemLog, eventService, dataSource, Clock.systemUTC(), SystemHostname::readDefault);
    }

    DiagnosticsReportService(String diagnosticsReportFile,
                             String reportCreateScript,
                             ScheduledExecutorService executorService,
                             ScriptRunner scriptRunner,
                             JsonWebTokenHandler tokenHandler,
                             String tmpDir,
                             String systemLog,
                             EventService eventService,
                             DataSource dataSource,
                             Clock clock) {
        this(diagnosticsReportFile, reportCreateScript, executorService, scriptRunner, tokenHandler,
                tmpDir, systemLog, eventService, dataSource, clock, () -> null);
    }

    DiagnosticsReportService(String diagnosticsReportFile,
                             String reportCreateScript,
                             ScheduledExecutorService executorService,
                             ScriptRunner scriptRunner,
                             JsonWebTokenHandler tokenHandler,
                             String tmpDir,
                             String systemLog,
                             EventService eventService,
                             DataSource dataSource,
                             Clock clock,
                             Supplier<String> systemHostnameSupplier) {
        this.tmpDirPath = Paths.get(tmpDir);
        this.reportFileName = diagnosticsReportFile;
        this.reportCreateScript = reportCreateScript;
        this.executorService = executorService;
        this.scriptRunner = scriptRunner;
        this.tokenHandler = tokenHandler;
        this.systemLog = Paths.get(systemLog);
        this.eventService = eventService;
        this.dataSource = dataSource;
        this.clock = clock;
        this.systemHostnameSupplier = systemHostnameSupplier;
    }

    private static final class Job {
        private final String jobId;
        private final DiagnosticsProfile profile;
        private final Path jobDir;
        private volatile DiagnosticsJobState state = DiagnosticsJobState.RUNNING;
        private volatile String error;
        private volatile boolean cancelled;
        private volatile PreviewResponse preview;
        private volatile Path artifactPath;
        private volatile Instant expiresAt;

        private Job(String jobId, DiagnosticsProfile profile, Path jobDir) {
            this.jobId = jobId;
            this.profile = profile;
            this.jobDir = jobDir;
        }
    }

    public DiagnosticsReportStatus startGeneration(String remoteAddress) throws IOException {
        return startGeneration(remoteAddress, DiagnosticsProfile.getDefault());
    }

    public synchronized DiagnosticsReportStatus startGeneration(String remoteAddress, DiagnosticsProfile profile)
            throws IOException {
        expireIfNeeded();
        if (profile == null) {
            throw new BadRequestException("diagnostics.report.invalidProfile");
        }
        if (currentJob != null && currentJob.state == DiagnosticsJobState.RUNNING) {
            throw new ConflictException("diagnostics.report.alreadyRunning");
        }
        if (currentJob != null) {
            cleanupJobDir(currentJob);
            currentJob.preview = null;
            currentJob.artifactPath = null;
        }

        Path jobDir = createSecureTempDirectory(tmpDirPath, "diag-job-");
        String jobId = generateJobId();
        Job job = new Job(jobId, profile, jobDir);
        currentJob = job;
        long submittedAtNanos = System.nanoTime();
        try {
            executorService.execute(() -> runJob(job, remoteAddress, submittedAtNanos));
        } catch (RuntimeException e) {
            job.state = DiagnosticsJobState.FAILED;
            job.error = "generation_failed";
            cleanupJobDir(job);
            throw e;
        }
        log.info("Starting diagnostics report job={} profile={}", jobId, profile);
        return new DiagnosticsReportStatus(jobId, profile, job.state, null);
    }

    private void runJob(Job job, String remoteAddress, long submittedAtNanos) {
        Path rawDir = null;
        try {
            if (isStale(job)) {
                return;
            }
            rawDir = createSecureTempDirectory(tmpDirPath, "diag-raw-");
            JsonWebToken systemTokenObject = tokenHandler.generateSystemToken();
            String systemToken = systemTokenObject != null ? systemTokenObject.getToken() : null;
            runReportScript(rawDir, remoteAddress, systemToken);
            if (isStale(job)) {
                return;
            }
            List<DiagnosticsReportBuilder.RawEntry> entries = collectEntries(rawDir);
            if (isStale(job)) {
                return;
            }
            Instant generatedAt = clock.instant();
            String reportId = generateReportId();
            String osHostname;
            try {
                osHostname = systemHostnameSupplier != null ? systemHostnameSupplier.get() : null;
            } catch (RuntimeException e) {
                osHostname = null;
            }
            DiagnosticsReportBuilder.BuiltReport built = DiagnosticsReportBuilder.build(
                    job.profile, reportId, DateTimeFormatter.ISO_INSTANT.format(generatedAt),
                    systemToken, entries, remoteAddress, osHostname);
            if (isStale(job)) {
                return;
            }
            Path artifact = job.jobDir.resolve(reportFileName);
            writeSecureFile(artifact, built.getZipBytes());
            PreviewResponse preview = new PreviewResponse(job.jobId, job.profile, DiagnosticsJobState.FINISHED,
                    built.getZipBytes().length, built.getFileCount(), built.getManifest(),
                    built.getSnippets(), built.getWarnings());
            synchronized (this) {
                if (job.cancelled || currentJob != job || job.state != DiagnosticsJobState.RUNNING) {
                    cleanupJobDir(job);
                    return;
                }
                job.preview = preview;
                job.artifactPath = artifact;
                job.state = DiagnosticsJobState.FINISHED;
                job.expiresAt = clock.instant().plus(JOB_EXPIRY);
            }
            scheduleExpiry(job);
            STATUS.info("Created diagnostics report!");
            log.info("Diagnostics report finished job={} profile={} files={} bytes={} durationMs={} secretsExcluded={} withheld={}",
                    job.jobId, job.profile, built.getFileCount(), built.getZipBytes().length,
                    elapsedMillis(submittedAtNanos),
                    built.getManifest().getRedactionCounts().getOrDefault("secrets", 0),
                    built.getManifest().getWithheld().size());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            failJob(job, e);
        } catch (Exception e) {
            failJob(job, e);
        } finally {
            deleteDirectoryQuietly(rawDir);
        }
    }

    private synchronized boolean isStale(Job job) {
        return job.cancelled || currentJob != job || job.state != DiagnosticsJobState.RUNNING;
    }

    private synchronized void failJob(Job job, Exception e) {
        if (job.cancelled || currentJob != job || job.state != DiagnosticsJobState.RUNNING) {
            return;
        }
        job.state = DiagnosticsJobState.FAILED;
        job.error = "generation_failed";
        job.preview = null;
        job.artifactPath = null;
        cleanupJobDir(job);
        log.error("Diagnostics report generation failed job={} profile={} error={}",
                job.jobId, job.profile, e.getClass().getSimpleName());
    }

    private void runReportScript(Path reportOutputDir, String remoteAddress, String systemToken)
            throws InterruptedException {
        try {
            // Runtime.exec rejects null argv elements; Doctor tool runs carry no
            // client address, so pass an explicit empty argument and keep the
            // manifest/redaction path null-safe (no client IP is recorded).
            String clientAddressArg = remoteAddress == null ? "" : remoteAddress;
            int result = scriptRunner.runScript(reportCreateScript,
                    reportOutputDir.toString(),
                    systemToken,
                    clientAddressArg);
            if (result != 0) {
                log.warn("Unexpected return code from report script: {}", result);
            }
        } catch (IOException e) {
            log.error("failed to run report script: {}", e.getClass().getSimpleName());
            // continue, so at least the system log is in the diagnostics report
        }
    }

    private List<DiagnosticsReportBuilder.RawEntry> collectEntries(Path reportOutputDir) throws IOException {
        Map<String, byte[]> entries = new TreeMap<>();
        if (Files.exists(reportOutputDir)) {
            try (Stream<Path> stream = Files.walk(reportOutputDir)) {
                List<Path> paths = stream.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
                for (Path path : paths) {
                    String relative = reportOutputDir.relativize(path).toString()
                            .replace(File.separatorChar, '/');
                    try {
                        entries.put(relative, Files.readAllBytes(path));
                    } catch (IOException e) {
                        log.warn("Could not read diagnostics entry {}: {}", relative, e.getClass().getSimpleName());
                        entries.put(relative, ("Could not read " + relative + ": "
                                + e.getClass().getName() + "\n").getBytes(StandardCharsets.UTF_8));
                    }
                }
            }
        }
        entries.put("eblocker-system.log", readSystemLog());
        entries.put("events.log", getEventsLog().getBytes(StandardCharsets.UTF_8));
        entries.put("netty-pool.txt", PooledByteBufAllocator.DEFAULT.dumpStats().getBytes(StandardCharsets.UTF_8));
        entries.put("custom-list-diagnostics.tsv", getCustomListDiagnosticsSafe().getBytes(StandardCharsets.UTF_8));

        List<DiagnosticsReportBuilder.RawEntry> result = new ArrayList<>();
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            result.add(new DiagnosticsReportBuilder.RawEntry(entry.getKey(), entry.getValue()));
        }
        return result;
    }

    private byte[] readSystemLog() {
        try {
            return Files.readAllBytes(systemLog);
        } catch (IOException e) {
            log.warn("Could not read diagnostics system log: {}", e.getClass().getSimpleName());
            return ("Could not read eblocker-system.log: " + e.getClass().getName() + "\n")
                    .getBytes(StandardCharsets.UTF_8);
        }
    }

    private String getEventsLog() {
        return eventService.getEvents().stream()
                .map(event -> event.toString() + "\n")
                .collect(Collectors.joining());
    }

    private String getCustomListDiagnosticsSafe() {
        try {
            return getCustomListDiagnostics();
        } catch (RuntimeException e) {
            log.warn("Could not generate custom list diagnostics: {}", e.getClass().getSimpleName());
            return "finding\tinspection_error\nLIST_DIAGNOSTICS_FAILED\t"
                    + e.getClass().getSimpleName() + "\n";
        }
    }

    private String getCustomListDiagnostics() {
        StringBuilder report = new StringBuilder("id\tname\ttype\tcategory\tformat\tenabled\tupdate_status\tupdate_error\tsource_host\tbytes\tlines\tblank_lines\tcandidate_rules\tsampled_rules\trecognized_sampled_rules\twildcard_only_lines\tfinding\tinspection_error\n");
        List<ExternalDefinition> definitions;
        try {
            definitions = dataSource.getAll(ExternalDefinition.class);
        } catch (RuntimeException e) {
            log.warn("Could not enumerate custom lists for diagnostics: {}", e.getClass().getSimpleName());
            return report.append("0\t\t\t\t\t\t\t\t\t-1\t0\t0\t0\t0\t0\t0\tLIST_ENUMERATION_FAILED\t")
                    .append(e.getClass().getSimpleName()).append('\n').toString();
        }
        if (definitions == null) {
            return report.append("0\t\t\t\t\t\t\t\t\t-1\t0\t0\t0\t0\t0\t0\tLIST_ENUMERATION_FAILED\tnull result\n").toString();
        }
        for (ExternalDefinition definition : definitions) {
            long bytes = -1;
            long lines = 0;
            long blanks = 0;
            long candidates = 0;
            long sampled = 0;
            long recognized = 0;
            long wildcards = 0;
            String inspectionError = "";
            try {
                Path path = Paths.get(definition.getFile());
                bytes = Files.size(path);
                try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.ISO_8859_1)) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        lines++;
                        if (line.isBlank()) blanks++;
                        String rule = line.strip();
                        if (!rule.isEmpty() && !rule.startsWith("!") && !rule.startsWith("#") && !rule.startsWith("[")) {
                            candidates++;
                            if (definition.getType() == Type.DOMAIN && sampled < 1000) {
                                sampled++;
                                if (isDomainRule(definition.getFormat(), rule)) recognized++;
                            }
                        }
                        if (rule.equals("*") || rule.equals("*$document") || rule.equals("$document")) wildcards++;
                    }
                }
            } catch (IOException | RuntimeException e) {
                log.warn("Could not inspect custom list {} for diagnostics: {}",
                        definition.getId(), e.getClass().getSimpleName());
                inspectionError = e.getClass().getSimpleName();
            }
            String sourceHost = "";
            if (definition.getUrl() != null) {
                try {
                    sourceHost = URI.create(definition.getUrl()).getHost();
                } catch (IllegalArgumentException e) {
                    sourceHost = "invalid URL";
                }
            }
            report.append(definition.getId()).append('\t')
                    .append(safe(definition.getName())).append('\t')
                    .append(definition.getType()).append('\t')
                    .append(definition.getCategory()).append('\t')
                    .append(definition.getFormat()).append('\t')
                    .append(definition.isEnabled()).append('\t')
                    .append(definition.getUpdateStatus()).append('\t')
                    .append(safe(definition.getUpdateError())).append('\t')
                    .append(safe(sourceHost)).append('\t')
                    .append(bytes).append('\t').append(lines).append('\t')
                    .append(blanks).append('\t').append(candidates).append('\t')
                    .append(sampled).append('\t').append(recognized).append('\t').append(wildcards).append('\t')
                    .append(inspectionError.isEmpty() ? (wildcards > 0 ? "UNIVERSAL_RULE" :
                            candidates == 0 ? "NO_RULES" :
                            sampled >= 10 && recognized * 2 < sampled ? "FORMAT_MISMATCH" :
                            definition.getUpdateError() != null ? "UPDATE_FAILED" : "NONE") : "INSPECTION_FAILED")
                    .append('\t').append(inspectionError).append('\n');
        }
        return report.toString();
    }

    private boolean isDomainRule(Format format, String rule) {
        if (format == Format.DOMAINS || format == Format.SQUID_ACL) {
            return InternetDomainName.isValid(rule.startsWith(".") ? rule.substring(1) : rule);
        }
        if (format == Format.ETC_HOSTS) {
            return rule.matches("[0-9.]+\\s+\\S+.*");
        }
        return false;
    }

    private String safe(String value) {
        return value == null ? "" : value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    public synchronized DiagnosticsReportStatus getStatus() {
        expireIfNeeded();
        if (currentJob == null) {
            return new DiagnosticsReportStatus(null, null, DiagnosticsJobState.NOT_STARTED, null);
        }
        return new DiagnosticsReportStatus(currentJob.jobId, currentJob.profile, currentJob.state, currentJob.error);
    }

    public synchronized PreviewResponse getPreview() {
        expireIfNeeded();
        if (currentJob == null) {
            throw new NotFoundException("diagnostics.report.notFound");
        }
        switch (currentJob.state) {
            case FINISHED:
                if (currentJob.preview == null || currentJob.artifactPath == null
                        || !Files.isRegularFile(currentJob.artifactPath)) {
                    throw new NotFoundException("diagnostics.report.artifactUnavailable");
                }
                return currentJob.preview;
            case RUNNING:
                throw new ConflictException("diagnostics.report.notFinished");
            case NOT_STARTED:
                throw new NotFoundException("diagnostics.report.notFound");
            default:
                throw new ConflictException("diagnostics.report.notAvailable");
        }
    }

    public synchronized byte[] downloadReport(String jobId) throws IOException {
        expireIfNeeded();
        if (jobId == null || jobId.trim().isEmpty()) {
            throw new NotFoundException("diagnostics.report.jobIdRequired");
        }
        if (currentJob == null || !currentJob.jobId.equals(jobId)) {
            throw new NotFoundException("diagnostics.report.notFound");
        }
        if (currentJob.state == DiagnosticsJobState.RUNNING) {
            throw new ConflictException("diagnostics.report.notFinished");
        }
        if (currentJob.state != DiagnosticsJobState.FINISHED) {
            throw new ConflictException("diagnostics.report.notAvailable");
        }
        Path artifact = currentJob.artifactPath;
        if (artifact == null || !Files.isRegularFile(artifact)) {
            currentJob.preview = null;
            throw new NotFoundException("diagnostics.report.artifactUnavailable");
        }
        byte[] report = Files.readAllBytes(artifact);
        currentJob.artifactPath = null;
        currentJob.preview = null;
        cleanupJobDir(currentJob);
        log.info("Diagnostics report downloaded job={} profile={} bytes={}",
                currentJob.jobId, currentJob.profile, report.length);
        return report;
    }

    public synchronized void cancel() {
        expireIfNeeded();
        if (currentJob == null) {
            return;
        }
        currentJob.cancelled = true;
        if (currentJob.state == DiagnosticsJobState.RUNNING || currentJob.state == DiagnosticsJobState.FINISHED) {
            currentJob.state = DiagnosticsJobState.CANCELLED;
        }
        currentJob.preview = null;
        currentJob.artifactPath = null;
        cleanupJobDir(currentJob);
        log.info("Diagnostics report cancelled job={} profile={}", currentJob.jobId, currentJob.profile);
    }

    /**
     * Cancels the current report job only when it matches {@code jobId}.
     * Used by the Doctor DIAGNOSTICS_REPORT run so cancelling/expiring a run
     * can never stop a newer report started through another path.
     */
    public synchronized boolean cancelIfJob(String jobId) {
        expireIfNeeded();
        if (currentJob == null || jobId == null || !currentJob.jobId.equals(jobId)) {
            return false;
        }
        cancel();
        return true;
    }

    /**
     * Starts report generation without recording a client address (Doctor
     * tool runs do not carry the admin-console client address into the
     * report/manifest).
     */
    public synchronized DiagnosticsReportStatus startGeneration(DiagnosticsProfile profile) throws IOException {
        return startGeneration(null, profile);
    }

    private void expireIfNeeded() {
        if (currentJob != null) {
            expireJobIfDue(currentJob);
        }
    }

    private void expireJobIfDue(Job job) {
        if (job.state != DiagnosticsJobState.FINISHED) {
            return;
        }
        Instant expiresAt = job.expiresAt;
        if (expiresAt != null && !clock.instant().isBefore(expiresAt)) {
            job.state = DiagnosticsJobState.EXPIRED;
            job.preview = null;
            job.artifactPath = null;
            cleanupJobDir(job);
            log.info("Diagnostics report expired job={} profile={}", job.jobId, job.profile);
        }
    }

    private void scheduleExpiry(Job job) {
        Instant expiresAt = job.expiresAt;
        if (expiresAt == null) {
            return;
        }
        long delayMillis = Math.max(1L, Duration.between(clock.instant(), expiresAt).toMillis());
        try {
            executorService.schedule(() -> {
                synchronized (DiagnosticsReportService.this) {
                    if (currentJob != job || job.state != DiagnosticsJobState.FINISHED) {
                        return;
                    }
                    if (job.expiresAt != null && !clock.instant().isBefore(job.expiresAt)) {
                        expireJobIfDue(job);
                    } else {
                        scheduleExpiry(job);
                    }
                }
            }, delayMillis, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            log.debug("Could not schedule diagnostics report expiry: {}", e.getClass().getSimpleName());
        }
    }

    private void cleanupJobDir(Job job) {
        if (job != null) {
            deleteDirectoryQuietly(job.jobDir);
        }
    }

    private void deleteDirectoryQuietly(Path directory) {
        if (directory == null) {
            return;
        }
        try {
            if (Files.exists(directory)) {
                FileUtils.deleteDirectory(directory);
            }
        } catch (IOException e) {
            log.warn("Could not clean up diagnostics report directory: {}", e.getClass().getSimpleName());
        }
    }

    private String generateJobId() {
        byte[] bytes = new byte[24];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String generateReportId() {
        byte[] bytes = new byte[16];
        secureRandom.nextBytes(bytes);
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(Character.forDigit((b >> 4) & 0x0f, 16));
            hex.append(Character.forDigit(b & 0x0f, 16));
        }
        return hex.toString();
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static Path createSecureTempDirectory(Path parent, String prefix) throws IOException {
        try {
            return Files.createTempDirectory(parent, prefix,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        } catch (UnsupportedOperationException e) {
            Path directory = Files.createTempDirectory(parent, prefix);
            try {
                Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
            } catch (UnsupportedOperationException ignored) {
                // non-POSIX file system
            }
            return directory;
        }
    }

    private static void writeSecureFile(Path file, byte[] data) throws IOException {
        try {
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) {
            Files.createFile(file);
        }
        Files.write(file, data);
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException ignored) {
            // non-POSIX file system
        }
    }
}
