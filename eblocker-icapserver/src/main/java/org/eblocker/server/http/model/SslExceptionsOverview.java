package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntry;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.data.ssl.SslSuggestionDismissal;
import org.eblocker.server.common.data.ssl.SslTempException;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExceptionsOverview {
    private List<SslTempException> tempExceptions = new ArrayList<>();
    private List<SslExactException> exactExceptions = new ArrayList<>();
    private List<SslExceptionAuditEntry> audit = new ArrayList<>();
    private List<SslSuggestionDismissal> dismissals = new ArrayList<>();

    public List<SslTempException> getTempExceptions() { return tempExceptions == null ? new ArrayList<>() : tempExceptions; }
    public void setTempExceptions(List<SslTempException> tempExceptions) { this.tempExceptions = tempExceptions == null ? new ArrayList<>() : tempExceptions; }
    public List<SslExactException> getExactExceptions() { return exactExceptions == null ? new ArrayList<>() : exactExceptions; }
    public void setExactExceptions(List<SslExactException> exactExceptions) { this.exactExceptions = exactExceptions == null ? new ArrayList<>() : exactExceptions; }
    public List<SslExceptionAuditEntry> getAudit() { return audit == null ? new ArrayList<>() : audit; }
    public void setAudit(List<SslExceptionAuditEntry> audit) { this.audit = audit == null ? new ArrayList<>() : audit; }
    public List<SslSuggestionDismissal> getDismissals() { return dismissals == null ? new ArrayList<>() : dismissals; }
    public void setDismissals(List<SslSuggestionDismissal> dismissals) { this.dismissals = dismissals == null ? new ArrayList<>() : dismissals; }
}
