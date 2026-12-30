package org.eblocker.server.common.developer;

public class DeveloperServiceStatus {

    private final String unit;
    private final String activeState;
    private final String subState;
    private final int restarts;

    public DeveloperServiceStatus(String unit, String activeState, String subState, int restarts) {
        this.unit = unit;
        this.activeState = activeState;
        this.subState = subState;
        this.restarts = restarts;
    }

    public String getUnit() {
        return unit;
    }

    public String getActiveState() {
        return activeState;
    }

    public String getSubState() {
        return subState;
    }

    public int getRestarts() {
        return restarts;
    }
}
