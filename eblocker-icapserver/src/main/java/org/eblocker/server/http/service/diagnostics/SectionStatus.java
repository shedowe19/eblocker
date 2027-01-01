package org.eblocker.server.http.service.diagnostics;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class SectionStatus {
    public enum Status {
        INCLUDED,
        REDACTED,
        SUMMARY,
        WITHHELD,
        UNCLASSIFIED
    }

    private final String id;
    private final String title;
    private final String entryPath;
    private final long bytes;
    private final Status status;
    private final String sha256;
    private final Map<String, Integer> redactions;
    private final int withheldCount;
    private final Integer originalLines;
    private final Integer includedLines;
    private final Integer lineLimit;
    private final String curation;

    public SectionStatus(String id, String title, String entryPath, long bytes, Status status,
                         String sha256, Map<String, Integer> redactions, int withheldCount) {
        this(id, title, entryPath, bytes, status, sha256, redactions, withheldCount, null, null, null, null);
    }

    public SectionStatus(String id, String title, String entryPath, long bytes, Status status,
                         String sha256, Map<String, Integer> redactions, int withheldCount,
                         Integer originalLines, Integer includedLines, Integer lineLimit, String curation) {
        this.id = id;
        this.title = title;
        this.entryPath = entryPath;
        this.bytes = bytes;
        this.status = status;
        this.sha256 = sha256;
        this.redactions = redactions == null || redactions.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(redactions));
        this.withheldCount = withheldCount;
        this.originalLines = originalLines;
        this.includedLines = includedLines;
        this.lineLimit = lineLimit;
        this.curation = curation;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getEntryPath() {
        return entryPath;
    }

    public long getBytes() {
        return bytes;
    }

    public Status getStatus() {
        return status;
    }

    public String getSha256() {
        return sha256;
    }

    public Map<String, Integer> getRedactions() {
        return redactions;
    }

    public int getWithheldCount() {
        return withheldCount;
    }

    public Integer getOriginalLines() {
        return originalLines;
    }

    public Integer getIncludedLines() {
        return includedLines;
    }

    public Integer getLineLimit() {
        return lineLimit;
    }

    public String getCuration() {
        return curation;
    }
}
