package org.eblocker.server.http.service.diagnostics;

import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds the profile-specific archive (entries, README.txt, manifest.json),
 * preview snippets and warnings. Runs SecretGuard in every profile and the
 * P2 redaction/pseudonymization engine with fail-closed verification for
 * SHORT and SUPPORT.
 */
public final class DiagnosticsReportBuilder {
    public static final String README_FILENAME = "README.txt";
    public static final String MANIFEST_FILENAME = "manifest.json";
    public static final String README_ENTRY = DiagnosticsReportService.PREFIX + README_FILENAME;
    public static final String MANIFEST_ENTRY = DiagnosticsReportService.PREFIX + MANIFEST_FILENAME;

    private static final int MAX_SNIPPET_LINES = 20;
    private static final int MAX_SNIPPET_BYTES = 2048;
    private static final int MAX_SECTION_LINES = 20;
    private static final long MAX_SECTION_BYTES = 2048L;

    private DiagnosticsReportBuilder() {
    }

    public static final class RawEntry {
        private final String relativePath;
        private final byte[] content;

        public RawEntry(String relativePath, byte[] content) {
            this.relativePath = relativePath;
            this.content = content;
        }

        public String getRelativePath() {
            return relativePath;
        }

        public byte[] getContent() {
            return content;
        }
    }

    public static final class BuiltReport {
        private final byte[] zipBytes;
        private final DiagnosticsManifest manifest;
        private final List<PreviewSnippet> snippets;
        private final List<String> warnings;
        private final int fileCount;

        public BuiltReport(byte[] zipBytes, DiagnosticsManifest manifest, List<PreviewSnippet> snippets,
                           List<String> warnings, int fileCount) {
            this.zipBytes = zipBytes;
            this.manifest = manifest;
            this.snippets = Collections.unmodifiableList(new ArrayList<>(snippets));
            this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
            this.fileCount = fileCount;
        }

        public byte[] getZipBytes() {
            return zipBytes;
        }

        public DiagnosticsManifest getManifest() {
            return manifest;
        }

        public List<PreviewSnippet> getSnippets() {
            return snippets;
        }

        public List<String> getWarnings() {
            return warnings;
        }

        public int getFileCount() {
            return fileCount;
        }
    }

    interface EntryVerifier {
        boolean isClean(String relativePath, byte[] content, DiagnosticsProfile profile,
                        RedactionContext context, String systemToken, boolean checkKnownValues);
    }

    private static final EntryVerifier DEFAULT_VERIFIER = (relativePath, content, profile, context,
                                                            systemToken, checkKnownValues) ->
            RedactionVerifier.check(relativePath, content, profile, context, systemToken, checkKnownValues).isClean();

    private static final class Planned {
        private final String relativePath;
        private final String entryPath;
        private final String sectionId;
        private final String title;
        private final byte[] rawBytes;
        private final SectionPlanner.Decision decision;
        private final boolean keyMaterial;
        private final boolean reservedName;
        private final boolean curated;
        private final byte[] guardedBytes;
        private final int secretCount;

        private Planned(String relativePath, String entryPath, String sectionId, String title,
                        byte[] rawBytes, SectionPlanner.Decision decision, boolean keyMaterial,
                        boolean reservedName, boolean curated, byte[] guardedBytes, int secretCount) {
            this.relativePath = relativePath;
            this.entryPath = entryPath;
            this.sectionId = sectionId;
            this.title = title;
            this.rawBytes = rawBytes;
            this.decision = decision;
            this.keyMaterial = keyMaterial;
            this.reservedName = reservedName;
            this.curated = curated;
            this.guardedBytes = guardedBytes;
            this.secretCount = secretCount;
        }
    }

    public static BuiltReport build(DiagnosticsProfile profile, String reportId, String generatedAt,
                                    String systemToken, List<RawEntry> rawEntries) throws IOException {
        return build(profile, reportId, generatedAt, systemToken, rawEntries, null,
                SystemHostname.readDefault(), DEFAULT_VERIFIER);
    }

    public static BuiltReport build(DiagnosticsProfile profile, String reportId, String generatedAt,
                                    String systemToken, List<RawEntry> rawEntries, String clientIp) throws IOException {
        return build(profile, reportId, generatedAt, systemToken, rawEntries, clientIp,
                SystemHostname.readDefault(), DEFAULT_VERIFIER);
    }

    public static BuiltReport build(DiagnosticsProfile profile, String reportId, String generatedAt,
                                    String systemToken, List<RawEntry> rawEntries, String clientIp,
                                    String osHostname) throws IOException {
        return build(profile, reportId, generatedAt, systemToken, rawEntries, clientIp, osHostname, DEFAULT_VERIFIER);
    }

    static BuiltReport build(DiagnosticsProfile profile, String reportId, String generatedAt,
                             String systemToken, List<RawEntry> rawEntries, String clientIp,
                             EntryVerifier verifier) throws IOException {
        return build(profile, reportId, generatedAt, systemToken, rawEntries, clientIp,
                SystemHostname.readDefault(), verifier);
    }

    static BuiltReport build(DiagnosticsProfile profile, String reportId, String generatedAt,
                             String systemToken, List<RawEntry> rawEntries, String clientIp,
                             String osHostname, EntryVerifier verifier) throws IOException {
        EntryVerifier effectiveVerifier = verifier == null ? DEFAULT_VERIFIER : verifier;
        Map<String, RawEntry> sorted = new TreeMap<>();
        if (rawEntries != null) {
            for (RawEntry entry : rawEntries) {
                if (entry == null || entry.getRelativePath() == null) {
                    continue;
                }
                String relativePath = normalizeRelativePath(entry.getRelativePath());
                if (!relativePath.isEmpty()) {
                    sorted.put(relativePath, entry);
                }
            }
        }

        // Phase 1: classify and apply SecretGuard (first pass) to non-curated entries.
        List<Planned> planned = new ArrayList<>();
        Map<String, byte[]> discoveryEntries = new TreeMap<>();
        for (Map.Entry<String, RawEntry> item : sorted.entrySet()) {
            String relativePath = item.getKey();
            byte[] rawBytes = item.getValue().getContent() == null ? new byte[0] : item.getValue().getContent();
            String entryPath = DiagnosticsReportService.PREFIX + relativePath;

            if (README_FILENAME.equals(relativePath) || MANIFEST_FILENAME.equals(relativePath)) {
                String sectionId = "unclassified:" + relativePath;
                planned.add(new Planned(relativePath, entryPath, sectionId, "Unclassified entry", rawBytes,
                        null, false, true, false, null, 0));
                continue;
            }
            boolean keyMaterial = SecretGuard.isKeyMaterialEntry(relativePath, rawBytes);
            SectionPlanner.Decision decision = SectionPlanner.plan(profile, relativePath, keyMaterial);
            boolean curated = !keyMaterial && !decision.getAction().equals(SectionPlanner.Action.WITHHOLD)
                    && profile == DiagnosticsProfile.SUPPORT
                    && decision.getAction() == SectionPlanner.Action.REDACT
                    && SectionPlanner.isCuratedLog(relativePath);
            byte[] guardedBytes = null;
            int secretCount = 0;
            if (!keyMaterial && decision.getAction() != SectionPlanner.Action.WITHHOLD) {
                if (!curated) {
                    SecretGuard.Result guarded = SecretGuard.sanitize(rawBytes, systemToken);
                    guardedBytes = guarded.getContent();
                    secretCount = guarded.getRedactions();
                } else {
                    guardedBytes = rawBytes;
                }
            }
            planned.add(new Planned(relativePath, entryPath, decision.getSectionId(), decision.getTitle(),
                    rawBytes, decision, keyMaterial, false, curated, guardedBytes, secretCount));
            if (profile == DiagnosticsProfile.SUPPORT && !curated && !keyMaterial && guardedBytes != null
                    && decision.getAction() != SectionPlanner.Action.WITHHOLD) {
                discoveryEntries.put(relativePath, guardedBytes);
            }
        }

        RedactionContext context = new RedactionContext();
        if (profile == DiagnosticsProfile.SUPPORT) {
            RedactionDiscovery.discover(discoveryEntries, clientIp, osHostname, context);
        }

        // Phase 2: scope + redaction/summary + verification per entry.
        List<SectionStatus> sections = new ArrayList<>();
        List<WithheldEntry> withheld = new ArrayList<>();
        Map<String, byte[]> included = new TreeMap<>();
        Map<String, byte[]> summaries = new LinkedHashMap<>();
        Map<String, byte[]> redactedSamples = new LinkedHashMap<>();
        int totalSecrets = 0;

        for (Planned entry : planned) {
            if (entry.reservedName) {
                withheld.add(new WithheldEntry(entry.sectionId, entry.entryPath, SectionPlanner.REASON_UNCLASSIFIED));
                sections.add(new SectionStatus(entry.sectionId, entry.title, entry.entryPath, 0,
                        SectionStatus.Status.WITHHELD, null, Collections.emptyMap(), 1));
                continue;
            }
            if (entry.keyMaterial || entry.decision.getAction() == SectionPlanner.Action.WITHHOLD) {
                String reason = entry.keyMaterial ? SectionPlanner.REASON_KEY_MATERIAL
                        : entry.decision.getWithheldReason();
                if (reason == null) {
                    reason = SectionPlanner.REASON_WITHHELD;
                }
                withheld.add(new WithheldEntry(entry.sectionId, entry.entryPath, reason));
                sections.add(new SectionStatus(entry.sectionId, entry.title, entry.entryPath, 0,
                        SectionStatus.Status.WITHHELD, null, Collections.emptyMap(), 1));
                continue;
            }

            RedactionContext.CounterState before = context.saveCounters();
            byte[] outBytes = null;
            Map<String, Integer> delta = Collections.emptyMap();
            SectionStatus.Status status;
            Integer originalLines = null;
            Integer includedLines = null;
            Integer lineLimit = null;
            String curation = null;

            switch (entry.decision.getAction()) {
                case INCLUDE: {
                    outBytes = entry.guardedBytes;
                    context.addSecrets(entry.secretCount);
                    if (!effectiveVerifier.isClean(entry.relativePath, outBytes, profile, context,
                            systemToken, false)) {
                        context.restoreCounters(before);
                        addVerificationWithheld(entry, withheld, sections);
                        continue;
                    }
                    delta = counterDelta(context, before);
                    if (profile == DiagnosticsProfile.DETAIL && entry.decision.isUnclassified()) {
                        status = SectionStatus.Status.UNCLASSIFIED;
                    } else {
                        status = delta.isEmpty() ? SectionStatus.Status.INCLUDED : SectionStatus.Status.REDACTED;
                    }
                    break;
                }
                case SUMMARY: {
                    byte[] summary = DiagnosticsSummaries.summarizeShort(entry.relativePath, entry.guardedBytes);
                    if (summary == null) {
                        context.restoreCounters(before);
                        withheld.add(new WithheldEntry(entry.sectionId, entry.entryPath,
                                SectionPlanner.REASON_WITHHELD));
                        sections.add(new SectionStatus(entry.sectionId, entry.title, entry.entryPath, 0,
                                SectionStatus.Status.WITHHELD, null, Collections.emptyMap(), 1));
                        continue;
                    }
                    context.addSecrets(entry.secretCount);
                    if (!effectiveVerifier.isClean(entry.relativePath, summary, DiagnosticsProfile.SHORT,
                            new RedactionContext(), systemToken, false)) {
                        context.restoreCounters(before);
                        addVerificationWithheld(entry, withheld, sections);
                        continue;
                    }
                    outBytes = summary;
                    delta = counterDelta(context, before);
                    status = SectionStatus.Status.SUMMARY;
                    summaries.put(entry.relativePath, summary);
                    break;
                }
                case REDACT:
                default: {
                    if (entry.curated && isBinaryOrCompressed(entry.rawBytes, entry.relativePath)) {
                        context.restoreCounters(before);
                        withheld.add(new WithheldEntry(entry.sectionId, entry.entryPath,
                                SectionPlanner.REASON_WITHHELD));
                        sections.add(new SectionStatus(entry.sectionId, entry.title, entry.entryPath, 0,
                                SectionStatus.Status.WITHHELD, null, Collections.emptyMap(), 1));
                        continue;
                    }
                    boolean changed;
                    if (entry.curated) {
                        LogCurator.Result curatedResult = LogCurator.curate(entry.rawBytes, systemToken,
                                SectionPlanner.isSeverityCuratedLog(entry.relativePath),
                                LogCurator.DEFAULT_LINE_LIMIT);
                        context.addSecrets(curatedResult.getSecretRedactions());
                        FreeTextRedactor redactor = new FreeTextRedactor(context);
                        String redactedText = "last.txt".equals(entry.relativePath)
                                ? redactor.redactLast(curatedResult.getText())
                                : redactor.redact(curatedResult.getText());
                        outBytes = redactedText.getBytes(StandardCharsets.UTF_8);
                        originalLines = curatedResult.getOriginalLines();
                        includedLines = curatedResult.getIncludedLines();
                        lineLimit = curatedResult.getLineLimit();
                        curation = curatedResult.getCuration();
                        changed = !Arrays.equals(outBytes, entry.rawBytes) || curatedResult.isTruncated()
                                || curatedResult.getOriginalLines() != curatedResult.getIncludedLines()
                                || curatedResult.getSecretRedactions() > 0;
                    } else {
                        context.addSecrets(entry.secretCount);
                        try {
                            outBytes = redactSupportEntry(entry, context);
                        } catch (StructuredRedactor.UnparseableException e) {
                            context.restoreCounters(before);
                            addVerificationWithheld(entry, withheld, sections);
                            continue;
                        }
                        changed = !Arrays.equals(outBytes, entry.guardedBytes) || entry.secretCount > 0;
                    }
                    if (!effectiveVerifier.isClean(entry.relativePath, outBytes, DiagnosticsProfile.SUPPORT,
                            context, systemToken, true)) {
                        context.restoreCounters(before);
                        addVerificationWithheld(entry, withheld, sections);
                        continue;
                    }
                    delta = counterDelta(context, before);
                    status = (changed || !delta.isEmpty()) ? SectionStatus.Status.REDACTED : SectionStatus.Status.INCLUDED;
                    redactedSamples.put(entry.relativePath, outBytes);
                    break;
                }
            }

            included.put(entry.relativePath, outBytes);
            totalSecrets += delta.getOrDefault("secrets", 0);
            sections.add(new SectionStatus(entry.sectionId, entry.title, entry.entryPath, outBytes.length,
                    status, sha256Hex(outBytes), delta, 0, originalLines, includedLines, lineLimit, curation));
        }

        String readme = buildReadme(profile);
        byte[] readmeBytes = readme.getBytes(StandardCharsets.UTF_8);
        if (!RedactionVerifier.checkGenerated(readmeBytes, systemToken)) {
            throw new IOException("Generated diagnostics README failed safety verification");
        }
        sections.add(0, new SectionStatus(SectionPlanner.README_SECTION_ID, SectionPlanner.README_TITLE,
                README_ENTRY, readmeBytes.length, SectionStatus.Status.INCLUDED,
                sha256Hex(readmeBytes), Collections.emptyMap(), 0));

        Map<String, Integer> redactionCounts = context.counterSnapshot();
        DiagnosticsManifest unsigned = new DiagnosticsManifest(
                DiagnosticsManifest.CURRENT_SCHEMA_VERSION, reportId, profile, profile.getScope(),
                profile.getAnonymization(), generatedAt, "", sections, redactionCounts, withheld);
        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        String manifestSha256 = sha256Hex(serializer.serialize(unsigned));
        DiagnosticsManifest manifest = unsigned.withManifestSha256(manifestSha256);
        byte[] manifestBytes = serializer.serialize(manifest);
        if (!RedactionVerifier.checkGenerated(manifestBytes, systemToken)) {
            throw new IOException("Generated diagnostics manifest failed safety verification");
        }

        byte[] zipBytes = buildZip(readmeBytes, manifestBytes, included);
        int fileCount = 2 + included.size();

        List<PreviewSnippet> snippets = buildSnippets(profile, reportId, generatedAt, manifest, readme,
                sections, summaries, redactedSamples, redactionCounts, zipBytes.length, fileCount);
        snippets = filterSafeSnippets(snippets, systemToken);
        List<String> warnings = buildWarnings(profile, withheld, sections,
                redactionCounts.getOrDefault("secrets", 0), osHostname);
        return new BuiltReport(zipBytes, manifest, snippets, warnings, fileCount);
    }

    private static byte[] redactSupportEntry(Planned entry, RedactionContext context) {
        byte[] guarded = entry.guardedBytes;
        String relativePath = entry.relativePath;
        switch (relativePath) {
            case "eblocker-status.log": {
                FreeTextRedactor redactor = new FreeTextRedactor(context);
                String text = redactor.redactStatus(FreeTextRedactor.decode(guarded));
                return FreeTextRedactor.encode(text, guarded);
            }
            case "devices.json":
                return requireStructured(StructuredRedactor.redactDevices(guarded, context));
            case "dns-settings.json":
                return requireStructured(StructuredRedactor.redactDnsSettings(guarded, context));
            case "dns-state.json":
                return requireStructured(StructuredRedactor.redactDnsState(guarded, context));
            case "tasks-stats.json":
            case "tasks-log.json":
                return requireStructured(StructuredRedactor.redactTasks(guarded, context));
            case "custom-list-diagnostics.tsv":
                return requireStructured(StructuredRedactor.redactCustomLists(guarded, context));
            case "dhcpd.leases": {
                FreeTextRedactor redactor = new FreeTextRedactor(context);
                String text = redactor.redactDhcpLeases(FreeTextRedactor.decode(guarded));
                return FreeTextRedactor.encode(text, guarded);
            }
            default: {
                FreeTextRedactor redactor = new FreeTextRedactor(context);
                String text = redactor.redact(FreeTextRedactor.decode(guarded));
                return FreeTextRedactor.encode(text, guarded);
            }
        }
    }

    private static byte[] requireStructured(StructuredRedactor.Result result) {
        if (result == null || result.isParseError() || result.getContent() == null) {
            throw new StructuredRedactor.UnparseableException("Structured diagnostics entry could not be parsed");
        }
        return result.getContent();
    }

    private static boolean isBinaryOrCompressed(byte[] content, String relativePath) {
        String lower = relativePath == null ? "" : relativePath.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".gz") || lower.endsWith(".xz") || lower.endsWith(".zip") || lower.endsWith(".bz2")
                || lower.endsWith(".zst") || lower.endsWith(".lz4")) {
            return true;
        }
        if (content == null) {
            return false;
        }
        int limit = Math.min(content.length, 8192);
        for (int i = 0; i < limit; i++) {
            if (content[i] == 0) {
                return true;
            }
        }
        return false;
    }

    private static void addVerificationWithheld(Planned entry, List<WithheldEntry> withheld,
                                                List<SectionStatus> sections) {
        withheld.add(new WithheldEntry(entry.sectionId, entry.entryPath,
                SectionPlanner.REASON_VERIFICATION_FAILED));
        sections.add(new SectionStatus(entry.sectionId, entry.title, entry.entryPath, 0,
                SectionStatus.Status.WITHHELD, null, Collections.emptyMap(), 1));
    }

    private static Map<String, Integer> counterDelta(RedactionContext context,
                                                     RedactionContext.CounterState before) {
        Map<String, Integer> after = context.counterSnapshot();
        Map<String, Integer> beforeSnapshot = before == null ? Collections.emptyMap() : snapshotOf(before);
        Map<String, Integer> delta = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : after.entrySet()) {
            int diff = entry.getValue() - beforeSnapshot.getOrDefault(entry.getKey(), 0);
            if (diff > 0) {
                delta.put(entry.getKey(), diff);
            }
        }
        return delta;
    }

    private static Map<String, Integer> snapshotOf(RedactionContext.CounterState state) {
        // CounterState is intentionally opaque; recompute via a temporary context is not possible,
        // so CounterState exposes a snapshot through this helper in RedactionContext.
        return state.snapshot();
    }

    private static byte[] buildZip(byte[] readmeBytes, byte[] manifestBytes, Map<String, byte[]> included)
            throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            putEntry(zip, README_ENTRY, readmeBytes);
            putEntry(zip, MANIFEST_ENTRY, manifestBytes);
            for (Map.Entry<String, byte[]> entry : included.entrySet()) {
                putEntry(zip, DiagnosticsReportService.PREFIX + entry.getKey(), entry.getValue());
            }
            zip.finish();
        }
        return out.toByteArray();
    }

    private static void putEntry(ZipOutputStream zip, String name, byte[] content) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0L);
        zip.putNextEntry(entry);
        zip.write(content);
        zip.closeEntry();
    }

    private static List<PreviewSnippet> buildSnippets(DiagnosticsProfile profile, String reportId,
                                                      String generatedAt, DiagnosticsManifest manifest,
                                                      String readme, List<SectionStatus> sections,
                                                      Map<String, byte[]> summaries,
                                                      Map<String, byte[]> redactedSamples,
                                                      Map<String, Integer> counts, int sizeBytes, int fileCount) {
        List<PreviewSnippet> snippets = new ArrayList<>();
        StringBuilder overview = new StringBuilder();
        overview.append("Profile: ").append(profile.name())
                .append(" (").append(profile.getDisplayName()).append(")\n")
                .append("Scope: ").append(profile.getScope()).append('\n')
                .append("Anonymization: ").append(profile.getAnonymization()).append('\n')
                .append("Generated: ").append(generatedAt).append('\n')
                .append("Report ID: ").append(reportId).append('\n')
                .append("Archive: ").append(sizeBytes).append(" bytes, ").append(fileCount).append(" files\n")
                .append("SecretGuard excluded: ").append(counts.getOrDefault("secrets", 0)).append(" secret span(s)\n");
        StringBuilder redactions = new StringBuilder();
        for (Map.Entry<String, Integer> count : counts.entrySet()) {
            if (count.getValue() != null && count.getValue() > 0) {
                if (redactions.length() > 0) {
                    redactions.append(", ");
                }
                redactions.append(count.getKey()).append('=').append(count.getValue());
            }
        }
        if (redactions.length() > 0) {
            overview.append("Redaction counts: ").append(redactions).append('\n');
        }
        overview.append("Withheld: ").append(manifest.getWithheld().size()).append('\n');
        snippets.add(snippet("overview", "Report overview", overview.toString()));
        snippets.add(snippet("readme", "README", readme));
        StringBuilder manifestExcerpt = new StringBuilder();
        manifestExcerpt.append("schemaVersion: ").append(manifest.getSchemaVersion()).append('\n')
                .append("reportId: ").append(manifest.getReportId()).append('\n')
                .append("manifestSha256: ").append(manifest.getManifestSha256()).append('\n')
                .append("sections: ").append(sections.size()).append('\n')
                .append("withheld: ").append(manifest.getWithheld().size()).append('\n')
                .append("redactionCounts: secrets=").append(counts.getOrDefault("secrets", 0)).append('\n');
        snippets.add(snippet("manifest", "Manifest excerpt", manifestExcerpt.toString()));
        StringBuilder sectionStatus = new StringBuilder();
        sectionStatus.append("status\tentry\n");
        for (SectionStatus section : sections) {
            sectionStatus.append(section.getStatus()).append('\t')
                    .append(section.getEntryPath()).append('\n');
        }
        snippets.add(snippet("sections", "Section status", sectionStatus.toString()));
        if (!summaries.isEmpty()) {
            Map.Entry<String, byte[]> first = summaries.entrySet().iterator().next();
            String content = new String(first.getValue(), StandardCharsets.UTF_8);
            snippets.add(snippet("summary", "Summary excerpt (" + first.getKey() + ")", content));
        }
        if (profile == DiagnosticsProfile.SUPPORT && !redactedSamples.isEmpty()) {
            String samplePath = pickSamplePath(redactedSamples);
            if (samplePath != null) {
                String content = new String(redactedSamples.get(samplePath), StandardCharsets.UTF_8);
                snippets.add(snippet("sample", "Redacted sample (" + samplePath + ")", content));
            }
        }
        return snippets;
    }

    private static String pickSamplePath(Map<String, byte[]> samples) {
        String[] preferred = {"journal_catalog.log", "eblocker-system.log", "eblocker-status.log",
                "devices.json", "iptables.txt"};
        for (String path : preferred) {
            if (samples.containsKey(path)) {
                return path;
            }
        }
        return samples.isEmpty() ? null : samples.keySet().iterator().next();
    }

    private static PreviewSnippet snippet(String id, String title, String content) {
        String normalized = content == null ? "" : content.replace("\r\n", "\n").replace('\r', '\n');
        boolean truncated = false;
        String[] lines = normalized.split("\n", -1);
        if (lines.length > MAX_SNIPPET_LINES) {
            normalized = String.join("\n", Arrays.copyOf(lines, MAX_SNIPPET_LINES));
            truncated = true;
        }
        if (normalized.getBytes(StandardCharsets.UTF_8).length > MAX_SNIPPET_BYTES) {
            int low = 0;
            int high = normalized.length();
            while (low < high) {
                int mid = (low + high + 1) >>> 1;
                if (normalized.substring(0, mid).getBytes(StandardCharsets.UTF_8).length <= MAX_SNIPPET_BYTES) {
                    low = mid;
                } else {
                    high = mid - 1;
                }
            }
            int end = low;
            if (end > 0 && Character.isHighSurrogate(normalized.charAt(end - 1))) {
                end--;
            }
            normalized = normalized.substring(0, end);
            truncated = true;
        }
        return new PreviewSnippet(id, title, normalized, truncated);
    }

    private static List<PreviewSnippet> filterSafeSnippets(List<PreviewSnippet> snippets, String systemToken) {
        List<PreviewSnippet> safe = new ArrayList<>();
        for (PreviewSnippet snippet : snippets) {
            byte[] content = snippet.getContent().getBytes(StandardCharsets.UTF_8);
            if (RedactionVerifier.checkGenerated(content, systemToken)) {
                safe.add(snippet);
            } else if ("overview".equals(snippet.getId()) || "readme".equals(snippet.getId())
                    || "manifest".equals(snippet.getId()) || "sections".equals(snippet.getId())) {
                // Generated metadata must always verify; otherwise fail closed at caller.
                throw new IllegalStateException("Generated preview snippet failed verification: " + snippet.getId());
            }
        }
        return safe;
    }

    private static List<String> buildWarnings(DiagnosticsProfile profile, List<WithheldEntry> withheld,
                                              List<SectionStatus> sections, int totalSecrets,
                                              String osHostname) {
        List<String> warnings = new ArrayList<>();
        if (profile == DiagnosticsProfile.SUPPORT) {
            String normalizedHostname = SystemHostname.normalizeCandidate(osHostname);
            if (normalizedHostname == null) {
                warnings.add("SUPPORT could not determine the local OS hostname (/etc/hostname or "
                        + "/proc/sys/kernel/hostname); bare hostname redaction may be incomplete.");
            } else if (normalizedHostname.indexOf('.') > 0
                    && SystemHostname.shortName(normalizedHostname) == null) {
                warnings.add("SUPPORT could not determine the short hostname label; "
                        + "bare short-hostname redaction may be incomplete.");
            }
        }
        if (profile == DiagnosticsProfile.DETAIL) {
            warnings.add("DETAIL profile contains raw local diagnostic data. Keep this archive local and "
                    + "do not upload it. Secrets are removed by SecretGuard in every profile.");
        } else if (profile == DiagnosticsProfile.SUPPORT) {
            warnings.add("SUPPORT replaces identifiers with consistent tokens and includes curated log excerpts "
                    + "of at most 500 lines per file. Free-text redaction is heuristic; review manifest.json "
                    + "before sharing.");
        }
        int pending = 0;
        int unclassifiedWithheld = 0;
        int keyMaterial = 0;
        int verificationFailed = 0;
        int other = 0;
        for (WithheldEntry entry : withheld) {
            if (SectionPlanner.REASON_PENDING_REDACTION.equals(entry.getReason())) {
                pending++;
            } else if (SectionPlanner.REASON_UNCLASSIFIED.equals(entry.getReason())) {
                unclassifiedWithheld++;
            } else if (SectionPlanner.REASON_KEY_MATERIAL.equals(entry.getReason())) {
                keyMaterial++;
            } else if (SectionPlanner.REASON_VERIFICATION_FAILED.equals(entry.getReason())) {
                verificationFailed++;
            } else {
                other++;
            }
        }
        if (profile != DiagnosticsProfile.DETAIL && pending > 0) {
            warnings.add("This build withholds " + pending + " section(s) whose automatic redaction or "
                    + "summarization is pending (fail-closed). See manifest withheld entries.");
        }
        if (verificationFailed > 0) {
            warnings.add("Post-redaction verification failed for " + verificationFailed
                    + " section(s); they were withheld fail-closed.");
        }
        warnings.add("Withheld entries: " + withheld.size() + " (pending_redaction=" + pending
                + ", unclassified=" + unclassifiedWithheld + ", key_material=" + keyMaterial
                + ", withheld=" + (other + verificationFailed) + ").");
        if (profile == DiagnosticsProfile.DETAIL) {
            int unclassifiedIncluded = 0;
            for (SectionStatus section : sections) {
                if (section.getStatus() == SectionStatus.Status.UNCLASSIFIED) {
                    unclassifiedIncluded++;
                }
            }
            if (unclassifiedIncluded > 0) {
                warnings.add("Unclassified entries included in DETAIL: " + unclassifiedIncluded
                        + ". Review manifest.json before sharing.");
            }
        }
        warnings.add("SecretGuard: " + totalSecrets + " secret span(s) excluded.");
        return warnings;
    }

    public static String buildReadme(DiagnosticsProfile profile) {
        StringBuilder builder = new StringBuilder();
        builder.append("eBlocker diagnostics report\n")
                .append("===========================\n\n")
                .append("Profile: ").append(profile.name()).append(" (").append(profile.getDisplayName()).append(")\n")
                .append("Scope: ").append(profile.getScope()).append('\n')
                .append("Anonymization: ").append(profile.getAnonymization()).append("\n\n")
                .append("About this profile:\n");
        switch (profile) {
            case SHORT:
                builder.append("SHORT is the default profile: minimal scope with aggregate output only.\n")
                        .append("It contains summaries with whitelisted counts and booleans only, no raw logs\n")
                        .append("and no personal identifiers. Unknown entries are withheld fail-closed.\n");
                break;
            case SUPPORT:
                builder.append("SUPPORT is the extended profile: structured fields are redacted and\n")
                        .append("free-text entries and log excerpts are pseudonymized with consistent\n")
                        .append("replacement tokens. Log excerpts are curated to at most 500 lines per file.\n")
                        .append("Discovered names are replaced even next to punctuation or in generic/short\n")
                        .append("forms; FQDNs (including localdomain, real TLDs with digits and paths),\n")
                        .append("unquoted SSIDs and malformed structured entries are handled fail-closed.\n")
                        .append("The local OS hostname is registered from the system hostname file and\n")
                        .append("replaced in bare syslog/journal prefixes with strict token boundaries.\n")
                        .append("Free-text redaction is still heuristic; unknown identifiers that match no\n")
                        .append("rule and were not discovered from structured sources may remain. Review\n")
                        .append("manifest.json before sharing.\n");
                break;
            case DETAIL:
            default:
                builder.append("DETAIL is the local detail analysis profile: full raw diagnostic data.\n")
                        .append("WARNING: This archive contains identifiers, network configuration and\n")
                        .append("raw logs. Keep it local and review it before sharing.\n");
                break;
        }
        builder.append('\n')
                .append("Pseudonym tokens (SUPPORT):\n")
                .append("Tokens are category-N in first-appearance order, for example device-1, host-1,\n")
                .append("mac-1, user-1, url-1, serial-1, devid-1, resolver-1, list-1, file-1, ssid-1.\n")
                .append("IPv4 and IPv6 addresses preserve subnet grouping as net-N-host-M (IPv4 /24,\n")
                .append("IPv6 /64; network addresses in CIDR notation use net-N/prefix). Distinct values\n")
                .append("get distinct tokens, the same value gets the same token across all entries.\n")
                .append("Literal values such as 0.0.0.0, 127.0.0.1, 255.255.255.0, :: and ::1 stay\n")
                .append("literal. The mapping is kept in memory only and is not stored in this archive.\n\n")
                .append("SecretGuard:\n")
                .append("Credentials, tokens, passwords, private keys, pre-shared keys and the run's\n")
                .append("system token are removed from every profile, including DETAIL. Removed spans\n")
                .append("are replaced with [excluded-secret]; entries that contain only key material are\n")
                .append("withheld. SecretGuard never copies matched secret text into the archive.\n\n")
                .append("Verification and withholding:\n")
                .append("Redacted and summarized sections are re-scanned before writing by an independent\n")
                .append("check (SecretGuard, separately defined PII detectors and a raw-substring scan\n")
                .append("for every discovered value outside emitted tokens). A section that fails\n")
                .append("verification, or a structured JSON/TSV entry that cannot be parsed/validated,\n")
                .append("is withheld with reason verification_failed and contributes no content or\n")
                .append("counters. Other withheld reasons are withheld, unclassified and key_material.\n")
                .append("Withheld entries never contain content.\n\n")
                .append("Curated log excerpts:\n")
                .append("SUPPORT includes at most 500 lines per log file (tail, plus WARN/ERROR lines\n")
                .append("for the system log and journal up to the same cap). Lines touched by SecretGuard\n")
                .append("are dropped and counted. Selection metadata is recorded per section in\n")
                .append("manifest.json (originalLines, includedLines, lineLimit, curation).\n\n")
                .append("Archive layout:\n")
                .append("- README.txt (this file)\n")
                .append("- manifest.json: schema version 2, profile, scope, anonymization, report ID,\n")
                .append("  generation time, section list with status/size/SHA-256/redactions and optional\n")
                .append("  log curation metadata, redaction counts per class, withheld entries and reasons,\n")
                .append("  manifestSha256 (the manifest itself is not listed in sections; its integrity is\n")
                .append("  covered by the top-level manifestSha256)\n")
                .append("- section files as listed in manifest.json\n\n")
                .append("This report was generated locally on this eBlocker and is never uploaded\n")
                .append("automatically.\n");
        return builder.toString();
    }

    private static String normalizeRelativePath(String path) {
        String normalized = path.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(data == null ? new byte[0] : data);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0x0f, 16));
                hex.append(Character.forDigit(b & 0x0f, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
