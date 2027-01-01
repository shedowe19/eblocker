package org.eblocker.server.common.diagnostics;

/**
 * Lifecycle state of the single bounded temporary exception of a
 * DEVICE_ANALYSIS run.
 */
public enum DeviceAnalysisExceptionStatus {
    ACTIVE,
    EXPIRED,
    ENDED
}
