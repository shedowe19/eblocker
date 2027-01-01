package org.eblocker.server.http.service;

/**
 * Thrown by WireGuardAuthorizationManagementService's DeviceChangeListener
 * when a device-driven authorization reconciliation fails while the caller
 * still holds the shared WireGuard peer monitor (DeviceService serializes
 * policy mutations with that monitor). DeviceService releases the monitor
 * and then transitions WireGuardServerService to the consistent fail-closed
 * AUS state without inverting the server -> peer lock order.
 */
public class WireGuardReconcileException extends IllegalStateException {

    public WireGuardReconcileException(String message, RuntimeException cause) {
        super(message, cause);
    }
}
