package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.eblocker.server.common.data.ssl.SslTempException;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslTempExceptionResult {
    private SslTempException exception;
    private String auditId;
    private String effect;

    public SslTempExceptionResult() {
    }

    public SslTempExceptionResult(SslTempException exception, String auditId, String effect) {
        this.exception = exception;
        this.auditId = auditId;
        this.effect = effect;
    }

    public SslTempException getException() { return exception; }
    public void setException(SslTempException exception) { this.exception = exception; }
    public String getAuditId() { return auditId; }
    public void setAuditId(String auditId) { this.auditId = auditId; }
    public String getEffect() { return effect; }
    public void setEffect(String effect) { this.effect = effect; }
}
