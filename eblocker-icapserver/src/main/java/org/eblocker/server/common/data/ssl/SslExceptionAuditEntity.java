package org.eblocker.server.common.data.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExceptionAuditEntity {
    private List<SslExceptionAuditEntry> entries = new ArrayList<>();

    public SslExceptionAuditEntity() {
    }

    public SslExceptionAuditEntity(List<SslExceptionAuditEntry> entries) {
        this.entries = entries == null ? new ArrayList<>() : new ArrayList<>(entries);
    }

    public List<SslExceptionAuditEntry> getEntries() { return entries == null ? new ArrayList<>() : entries; }
    public void setEntries(List<SslExceptionAuditEntry> entries) { this.entries = entries == null ? new ArrayList<>() : entries; }
}
