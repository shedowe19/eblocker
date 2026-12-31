package org.eblocker.server.common.data.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExactExceptionsEntity {
    private List<SslExactException> exceptions = new ArrayList<>();

    public SslExactExceptionsEntity() {
    }

    public SslExactExceptionsEntity(List<SslExactException> exceptions) {
        this.exceptions = exceptions == null ? new ArrayList<>() : new ArrayList<>(exceptions);
    }

    public List<SslExactException> getExceptions() { return exceptions == null ? new ArrayList<>() : exceptions; }
    public void setExceptions(List<SslExactException> exceptions) { this.exceptions = exceptions == null ? new ArrayList<>() : exceptions; }
}
