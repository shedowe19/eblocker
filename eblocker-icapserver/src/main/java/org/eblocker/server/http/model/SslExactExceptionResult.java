package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.eblocker.server.common.data.ssl.SslExactException;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExactExceptionResult {
    private SslExactException exception;
    private String auditId;

    public SslExactExceptionResult() {
    }

    public SslExactExceptionResult(SslExactException exception, String auditId) {
        this.exception = exception;
        this.auditId = auditId;
    }

    public SslExactException getException() { return exception; }
    public void setException(SslExactException exception) { this.exception = exception; }
    public String getAuditId() { return auditId; }
    public void setAuditId(String auditId) { this.auditId = auditId; }
}
