package org.eblocker.server.http.model;

/**
 * One field or line validation error for a provider profile or imported
 * wg-quick configuration. {@code code} is stable; {@code message} is a safe
 * static description and never contains secret values or raw root-cause text.
 */
public class WireGuardProviderFieldError {

    private String field;
    private Integer line;
    private String code;
    private String message;

    public WireGuardProviderFieldError() {
    }

    public WireGuardProviderFieldError(String field, Integer line, String code, String message) {
        this.field = field;
        this.line = line;
        this.code = code;
        this.message = message;
    }

    public String getField() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }

    public Integer getLine() {
        return line;
    }

    public void setLine(Integer line) {
        this.line = line;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
