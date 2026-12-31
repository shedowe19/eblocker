package org.eblocker.server.http.backup;

/**
 * Root payload of the v7 WireGuard backup entry. Contains the server
 * experiment state and the outgoing provider profiles. Secrets inside the
 * nested models are annotated with {@code @JsonEncrypt} and are encrypted
 * with the backup password by the backup {@link BackupSerializer}.
 */
public class WireGuardBackup {
    private String format;
    private WireGuardServerBackup server;
    private WireGuardProviderBackup provider;

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public WireGuardServerBackup getServer() {
        return server;
    }

    public void setServer(WireGuardServerBackup server) {
        this.server = server;
    }

    public WireGuardProviderBackup getProvider() {
        return provider;
    }

    public void setProvider(WireGuardProviderBackup provider) {
        this.provider = provider;
    }
}
