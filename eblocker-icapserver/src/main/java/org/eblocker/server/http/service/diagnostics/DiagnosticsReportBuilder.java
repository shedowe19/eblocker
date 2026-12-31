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
 * preview snippets and warnings. Runs SecretGuard over every entry.
 */
public final class DiagnosticsReportBuilder {
    public static final String README_FILENAME = "README.txt";
    public static final String MANIFEST_FILENAME = "manifest.json";
    public static final String README_ENTRY = DiagnosticsReportService.PREFIX + README_FILENAME;
    public static final String MANIFEST_ENTRY = DiagnosticsReportService.PREFIX + MANIFEST_FILENAME;

    private static final int MAX_SNIPPET_LINES = 20;
    private static final int MAX_SNIPPET_BYTES = 2048;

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

    public static BuiltReport build(DiagnosticsProfile profile, String reportId, String generatedAt,
                                    String systemToken, List<RawEntry> rawEntries) throws IOException {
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

        List<SectionStatus> sections = new ArrayList<>();
        List<WithheldEntry> withheld = new ArrayList<>();
        Map<String, byte[]> included = new TreeMap<>();
        Map<String, byte[]> summaries = new LinkedHashMap<>();
        int totalSecrets = 0;

        for (Map.Entry<String, RawEntry> item : sorted.entrySet()) {
            String relativePath = item.getKey();
            byte[] rawBytes = item.getValue().getContent() == null ? new byte[0] : item.getValue().getContent();
            String entryPath = DiagnosticsReportService.PREFIX + relativePath;

            if (README_FILENAME.equals(relativePath) || MANIFEST_FILENAME.equals(relativePath)) {
                String sectionId = "unclassified:" + relativePath;
                withheld.add(new WithheldEntry(sectionId, entryPath, SectionPlanner.REASON_UNCLASSIFIED));
                sections.add(new SectionStatus(sectionId, "Unclassified entry", entryPath, 0,
                        SectionStatus.Status.WITHHELD, null, Collections.emptyMap(), 1));
                continue;
            }

            boolean keyMaterial = SecretGuard.isKeyMaterialEntry(relativePath, rawBytes);
            SectionPlanner.Decision decision = SectionPlanner.plan(profile, relativePath, keyMaterial);
            String sectionId = decision.getSectionId();
            String title = decision.getTitle();

            if (keyMaterial) {
                withheld.add(new WithheldEntry(sectionId, entryPath, SectionPlanner.REASON_KEY_MATERIAL));
                sections.add(new SectionStatus(sectionId, title, entryPath, 0,
                        SectionStatus.Status.WITHHELD, null, Collections.emptyMap(), 1));
                continue;
            }

            SecretGuard.Result guarded = SecretGuard.sanitize(rawBytes, systemToken);
            int redactions = guarded.getRedactions();
            totalSecrets += redactions;
            Map<String, Integer> sectionRedactions = redactions > 0
                    ? Collections.singletonMap("secrets", redactions)
                    : Collections.emptyMap();
            byte[] guardedBytes = guarded.getContent();

            switch (decision.getAction()) {
                case INCLUDE: {
                    SectionStatus.Status status = decision.isUnclassified()
                            ? SectionStatus.Status.UNCLASSIFIED
                            : (redactions > 0 ? SectionStatus.Status.REDACTED : SectionStatus.Status.INCLUDED);
                    included.put(relativePath, guardedBytes);
                    sections.add(new SectionStatus(sectionId, title, entryPath, guardedBytes.length,
                            status, sha256Hex(guardedBytes), sectionRedactions, 0));
                    break;
                }
                case SUMMARY: {
                    byte[] summaryBytes = DiagnosticsSummaries.summarizeShort(relativePath, guardedBytes);
                    if (summaryBytes == null) {
                        withheld.add(new WithheldEntry(sectionId, entryPath, SectionPlanner.REASON_PENDING_REDACTION));
                        sections.add(new SectionStatus(sectionId, title, entryPath, 0,
                                SectionStatus.Status.WITHHELD, null, sectionRedactions, 1));
                    } else {
                        included.put(relativePath, summaryBytes);
                        sections.add(new SectionStatus(sectionId, title, entryPath, summaryBytes.length,
                                SectionStatus.Status.SUMMARY, sha256Hex(summaryBytes), sectionRedactions, 0));
                        if (!summaries.containsKey(relativePath)) {
                            summaries.put(relativePath, summaryBytes);
                        }
                    }
                    break;
                }
                case WITHHOLD:
                default: {
                    withheld.add(new WithheldEntry(sectionId, entryPath, decision.getWithheldReason()));
                    sections.add(new SectionStatus(sectionId, title, entryPath, 0,
                            SectionStatus.Status.WITHHELD, null, sectionRedactions, 1));
                    break;
                }
            }
        }

        String readme = buildReadme(profile);
        byte[] readmeBytes = readme.getBytes(StandardCharsets.UTF_8);
        sections.add(0, new SectionStatus(SectionPlanner.README_SECTION_ID, SectionPlanner.README_TITLE,
                README_ENTRY, readmeBytes.length, SectionStatus.Status.INCLUDED,
                sha256Hex(readmeBytes), Collections.emptyMap(), 0));

        Map<String, Integer> redactionCounts = new LinkedHashMap<>();
        redactionCounts.put("secrets", totalSecrets);

        DiagnosticsManifest unsigned = new DiagnosticsManifest(
                DiagnosticsManifest.CURRENT_SCHEMA_VERSION, reportId, profile, profile.getScope(),
                profile.getAnonymization(), generatedAt, "", sections, redactionCounts, withheld);
        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        String manifestSha256 = sha256Hex(serializer.serialize(unsigned));
        DiagnosticsManifest manifest = unsigned.withManifestSha256(manifestSha256);
        byte[] manifestBytes = serializer.serialize(manifest);

        byte[] zipBytes = buildZip(readmeBytes, manifestBytes, included);
        int fileCount = 2 + included.size();

        List<PreviewSnippet> snippets = buildSnippets(profile, reportId, generatedAt, manifest, readme,
                sections, summaries, totalSecrets, zipBytes.length, fileCount);
        List<String> warnings = buildWarnings(profile, withheld, sections, totalSecrets);

        return new BuiltReport(zipBytes, manifest, snippets, warnings, fileCount);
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
        zip.putNextEntry(entry);
        zip.write(content);
        zip.closeEntry();
    }

    private static List<PreviewSnippet> buildSnippets(DiagnosticsProfile profile, String reportId,
                                                      String generatedAt, DiagnosticsManifest manifest,
                                                      String readme, List<SectionStatus> sections,
                                                      Map<String, byte[]> summaries, int totalSecrets,
                                                      int sizeBytes, int fileCount) {
        List<PreviewSnippet> snippets = new ArrayList<>();
        StringBuilder overview = new StringBuilder();
        overview.append("Profile: ").append(profile.name())
                .append(" (").append(profile.getDisplayName()).append(")\n")
                .append("Scope: ").append(profile.getScope()).append('\n')
                .append("Anonymization: ").append(profile.getAnonymization()).append('\n')
                .append("Generated: ").append(generatedAt).append('\n')
                .append("Report ID: ").append(reportId).append('\n')
                .append("Archive: ").append(sizeBytes).append(" bytes, ").append(fileCount).append(" files\n")
                .append("SecretGuard excluded: ").append(totalSecrets).append(" secret span(s)\n");
        snippets.add(snippet("overview", "Report overview", overview.toString()));
        snippets.add(snippet("readme", "README", readme));
        StringBuilder manifestExcerpt = new StringBuilder();
        manifestExcerpt.append("schemaVersion: ").append(manifest.getSchemaVersion()).append('\n')
                .append("reportId: ").append(manifest.getReportId()).append('\n')
                .append("manifestSha256: ").append(manifest.getManifestSha256()).append('\n')
                .append("sections: ").append(sections.size()).append('\n')
                .append("withheld: ").append(manifest.getWithheld().size()).append('\n')
                .append("redactionCounts: secrets=").append(totalSecrets).append('\n');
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
        return snippets;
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

    private static List<String> buildWarnings(DiagnosticsProfile profile, List<WithheldEntry> withheld,
                                              List<SectionStatus> sections, int totalSecrets) {
        List<String> warnings = new ArrayList<>();
        if (profile == DiagnosticsProfile.DETAIL) {
            warnings.add("DETAIL profile contains raw local diagnostic data. Keep this archive local and "
                    + "do not upload it. Secrets are removed by SecretGuard in every profile.");
        }
        int pending = 0;
        int unclassifiedWithheld = 0;
        int keyMaterial = 0;
        int other = 0;
        for (WithheldEntry entry : withheld) {
            if (SectionPlanner.REASON_PENDING_REDACTION.equals(entry.getReason())) {
                pending++;
            } else if (SectionPlanner.REASON_UNCLASSIFIED.equals(entry.getReason())) {
                unclassifiedWithheld++;
            } else if (SectionPlanner.REASON_KEY_MATERIAL.equals(entry.getReason())) {
                keyMaterial++;
            } else {
                other++;
            }
        }
        if (profile != DiagnosticsProfile.DETAIL && pending > 0) {
            warnings.add("This build withholds " + pending + " section(s) whose automatic redaction or "
                    + "summarization is pending (fail-closed). See manifest withheld entries.");
        }
        warnings.add("Withheld entries: " + withheld.size() + " (pending_redaction=" + pending
                + ", unclassified=" + unclassifiedWithheld + ", key_material=" + keyMaterial
                + ", withheld=" + other + ").");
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
                        .append("It is intended to contain no personal identifiers and no raw logs.\n");
                break;
            case SUPPORT:
                builder.append("SUPPORT is intended for extended scope with consistent replacement names\n")
                        .append("across all entries. Automatic redaction of free text is not yet implemented\n")
                        .append("in this build; affected sections are withheld (fail-closed).\n");
                break;
            case DETAIL:
            default:
                builder.append("DETAIL is the local detail analysis profile: full raw diagnostic data.\n")
                        .append("WARNING: This archive contains identifiers, network configuration and\n")
                        .append("raw logs. Keep it local and review it before sharing.\n");
                break;
        }
        builder.append('\n')
                .append("SecretGuard:\n")
                .append("Credentials, tokens, passwords, private keys, pre-shared keys and the run's\n")
                .append("system token are removed from every profile, including DETAIL. Removed spans\n")
                .append("are replaced with [excluded-secret]; entries that contain only key material are\n")
                .append("withheld. SecretGuard never copies matched secret text into the archive.\n\n");
        if (profile != DiagnosticsProfile.DETAIL) {
            builder.append("Fail-closed note:\n")
                    .append("Sections whose automatic summarization or redaction is pending are withheld\n")
                    .append("and listed in manifest.json with a reason.\n\n");
        }
        builder.append("Archive layout:\n")
                .append("- README.txt (this file)\n")
                .append("- manifest.json: profile, scope, anonymization, report ID, generation time,\n")
                .append("  section list with status/size/SHA-256, redaction counts and withheld entries\n")
                .append("  (manifest.json itself is not listed in sections; its integrity is covered\n")
                .append("  by the top-level manifestSha256)\n")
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
