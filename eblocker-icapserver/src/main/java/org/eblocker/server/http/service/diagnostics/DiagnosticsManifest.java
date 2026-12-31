package org.eblocker.server.http.service.diagnostics;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;

public final class DiagnosticsManifest {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    private final int schemaVersion;
    private final String reportId;
    private final DiagnosticsProfile profile;
    private final DiagnosticsScope scope;
    private final AnonymizationMode anonymization;
    private final String generatedAt;
    private final String manifestSha256;
    private final List<SectionStatus> sections;
    private final Map<String, Integer> redactionCounts;
    private final List<WithheldEntry> withheld;

    public DiagnosticsManifest(int schemaVersion, String reportId, DiagnosticsProfile profile,
                               DiagnosticsScope scope, AnonymizationMode anonymization, String generatedAt,
                               String manifestSha256, List<SectionStatus> sections,
                               Map<String, Integer> redactionCounts, List<WithheldEntry> withheld) {
        this.schemaVersion = schemaVersion;
        this.reportId = reportId;
        this.profile = profile;
        this.scope = scope;
        this.anonymization = anonymization;
        this.generatedAt = generatedAt;
        this.manifestSha256 = manifestSha256;
        this.sections = sections == null ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(sections));
        this.redactionCounts = redactionCounts == null ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(redactionCounts));
        this.withheld = withheld == null ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(withheld));
    }

    public DiagnosticsManifest withManifestSha256(String sha256) {
        return new DiagnosticsManifest(schemaVersion, reportId, profile, scope, anonymization, generatedAt,
                sha256, sections, redactionCounts, withheld);
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    public String getReportId() {
        return reportId;
    }

    public DiagnosticsProfile getProfile() {
        return profile;
    }

    public DiagnosticsScope getScope() {
        return scope;
    }

    public AnonymizationMode getAnonymization() {
        return anonymization;
    }

    public String getGeneratedAt() {
        return generatedAt;
    }

    public String getManifestSha256() {
        return manifestSha256;
    }

    public List<SectionStatus> getSections() {
        return sections;
    }

    public Map<String, Integer> getRedactionCounts() {
        return redactionCounts;
    }

    public List<WithheldEntry> getWithheld() {
        return withheld;
    }
}
