package org.eblocker.server.common.data.backup;

/**
 * Server-side proof that a current, complete export was verified with the correct password
 * and that the configuration has not changed since the export.
 */
public class FactoryResetVerificationResult {
    private String token;
    private long expiresAt;

    public FactoryResetVerificationResult() {
    }

    public FactoryResetVerificationResult(String token, long expiresAt) {
        this.token = token;
        this.expiresAt = expiresAt;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public long getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(long expiresAt) {
        this.expiresAt = expiresAt;
    }
}
