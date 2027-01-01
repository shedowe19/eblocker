package org.eblocker.server.common.tor;

/**
 * One entry of {@code GETINFO stream-status}.
 */
public final class TorStreamInfo {

    private final String id;
    private final String status;
    private final String circuitId;
    private final String target;
    private final String purpose;

    public TorStreamInfo(String id, String status, String circuitId, String target, String purpose) {
        this.id = id;
        this.status = status;
        this.circuitId = circuitId;
        this.target = target;
        this.purpose = purpose;
    }

    public String getId() {
        return id;
    }

    public String getStatus() {
        return status;
    }

    public String getCircuitId() {
        return circuitId;
    }

    public String getTarget() {
        return target;
    }

    public String getPurpose() {
        return purpose;
    }
}
