package org.eblocker.server.common.data.backup;

/**
 * Request body for performing a factory reset after a verified export.
 */
public class FactoryResetRequest {
    private String token;

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }
}
