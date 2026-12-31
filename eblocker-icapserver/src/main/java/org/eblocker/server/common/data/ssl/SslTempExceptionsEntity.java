package org.eblocker.server.common.data.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslTempExceptionsEntity {
    private List<SslTempException> exceptions = new ArrayList<>();

    public SslTempExceptionsEntity() {
    }

    public SslTempExceptionsEntity(List<SslTempException> exceptions) {
        this.exceptions = exceptions == null ? new ArrayList<>() : new ArrayList<>(exceptions);
    }

    public List<SslTempException> getExceptions() { return exceptions == null ? new ArrayList<>() : exceptions; }
    public void setExceptions(List<SslTempException> exceptions) { this.exceptions = exceptions == null ? new ArrayList<>() : exceptions; }
}
