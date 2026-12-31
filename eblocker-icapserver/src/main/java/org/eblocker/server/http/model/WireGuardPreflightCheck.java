package org.eblocker.server.http.model;

/**
 * One preflight check with a stable id, PASS/WARN/FAIL status, i18n message
 * key and a secret-free measured value for the UI.
 */
public class WireGuardPreflightCheck {

    public static final String PASS = "PASS";
    public static final String WARN = "WARN";
    public static final String FAIL = "FAIL";

    private String id;
    private String status;
    private String messageKey;
    private String value;

    public WireGuardPreflightCheck() {
    }

    public WireGuardPreflightCheck(String id, String status, String messageKey, String value) {
        this.id = id;
        this.status = status;
        this.messageKey = messageKey;
        this.value = value;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getMessageKey() {
        return messageKey;
    }

    public void setMessageKey(String messageKey) {
        this.messageKey = messageKey;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }
}
