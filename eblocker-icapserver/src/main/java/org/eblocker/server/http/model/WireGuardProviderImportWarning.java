package org.eblocker.server.http.model;

/**
 * Non-blocking warning produced by the wg-quick importer (for example
 * {@code listen_port_ignored} or {@code persistent_keepalive_zero}).
 */
public class WireGuardProviderImportWarning {

    private String code;
    private Integer line;
    private String field;
    private String message;

    public WireGuardProviderImportWarning() {
    }

    public WireGuardProviderImportWarning(String code, Integer line, String field, String message) {
        this.code = code;
        this.line = line;
        this.field = field;
        this.message = message;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public Integer getLine() {
        return line;
    }

    public void setLine(Integer line) {
        this.line = line;
    }

    public String getField() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
