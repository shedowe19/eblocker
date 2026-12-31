package org.eblocker.server.common.data.backup;

/**
 * Request body for performing a factory reset after a verified export.
 */
public class FactoryResetRequest {
    private String token;
    private String password;
    private boolean confirmed;

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public boolean isConfirmed() { return confirmed; }
    public void setConfirmed(boolean confirmed) { this.confirmed = confirmed; }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }
}
