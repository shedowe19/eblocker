package org.eblocker.server.common.tor;

/**
 * One entry of {@code GETINFO circuit-status}.
 */
public final class TorCircuitInfo {

    private final String id;
    private final String status;
    private final String path;
    private final String exitFingerprint;
    private final String exitNickname;
    private final String purpose;

    public TorCircuitInfo(String id, String status, String path, String exitFingerprint,
                          String exitNickname, String purpose) {
        this.id = id;
        this.status = status;
        this.path = path;
        this.exitFingerprint = exitFingerprint;
        this.exitNickname = exitNickname;
        this.purpose = purpose;
    }

    public String getId() {
        return id;
    }

    public String getStatus() {
        return status;
    }

    public String getPath() {
        return path;
    }

    public String getExitFingerprint() {
        return exitFingerprint;
    }

    public String getExitNickname() {
        return exitNickname;
    }

    public String getPurpose() {
        return purpose;
    }
}
