package org.eblocker.server.common.data.dns;

public class LocalDnsZoneValidationException extends IllegalArgumentException {
    private final String code;

    public LocalDnsZoneValidationException(String code, String message) {
        super(code + ": " + message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
