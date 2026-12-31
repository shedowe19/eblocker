package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;

/**
 * Computes effective WireGuard authorization for a device.
 *
 * Authorization is independent from the generic Device enabled/paused state:
 * global WireGuard state -> (device grant OR assigned-user grant). The
 * transient operating user is intentionally ignored. Built-in system users
 * carry no real-user grant; only the device-specific grant applies.
 */
@Singleton
public class WireGuardAuthorizationService {

    public enum Reason {
        ALLOWED,
        ALLOWED_NO_ASSIGNED_USER,
        GLOBAL_DISABLED,
        DEVICE_DISABLED,
        DEVICE_NOT_FOUND,
        USER_NOT_FOUND,
        USER_INCONSISTENT,
        USER_DISABLED
    }

    public static final class Decision {
        private final boolean allowed;
        private final Reason reason;
        private final Integer assignedUserId;
        private final boolean userPermissionRequired;

        private Decision(boolean allowed, Reason reason, Integer assignedUserId,
                         boolean userPermissionRequired) {
            this.allowed = allowed;
            this.reason = reason;
            this.assignedUserId = assignedUserId;
            this.userPermissionRequired = userPermissionRequired;
        }

        public boolean isAllowed() {
            return allowed;
        }

        public Reason getReason() {
            return reason;
        }

        public Integer getAssignedUserId() {
            return assignedUserId;
        }

        public boolean isUserPermissionRequired() {
            return userPermissionRequired;
        }
    }

    private final DataSource dataSource;
    private final UserService userService;

    @Inject
    public WireGuardAuthorizationService(DataSource dataSource, UserService userService) {
        this.dataSource = dataSource;
        this.userService = userService;
    }

    public Decision evaluate(Device device) {
        if (device == null) {
            return denied(Reason.DEVICE_NOT_FOUND, null, false);
        }
        return evaluate(device, dataSource.getWireGuardServerState());
    }

    /**
     * Evaluates against an already captured global state so aggregate views
     * describe one control-plane instant.
     */
    public Decision evaluate(Device device, boolean globalEnabled) {
        if (device == null) {
            return denied(Reason.DEVICE_NOT_FOUND, null, false);
        }
        Decision devicePolicy = evaluateDevicePolicy(device);
        if (!globalEnabled) {
            return denied(Reason.GLOBAL_DISABLED, devicePolicy.getAssignedUserId(),
                    devicePolicy.isUserPermissionRequired());
        }
        return devicePolicy;
    }

    public boolean isAllowed(Device device) {
        return evaluate(device).isAllowed();
    }

    /**
     * Evaluates the device/user part of the policy without the global
     * WireGuard server state. Runtime peer reconciliation and preflight use
     * this because the persisted global state may still be off while peers
     * are prepared for start.
     */
    public Decision evaluateDevicePolicy(Device device) {
        if (device == null) {
            return denied(Reason.DEVICE_NOT_FOUND, null, false);
        }
        int assignedUserId = device.getAssignedUser();
        UserModule assignedUser = userService.getUserById(assignedUserId);

        if (assignedUser == null) {
            return denied(Reason.USER_NOT_FOUND, assignedUserId, true);
        }
        if (assignedUser.isSystem()) {
            if (assignedUserId != device.getDefaultSystemUser()) {
                return denied(Reason.USER_INCONSISTENT, assignedUserId, true);
            }
            // A device-specific system user represents no real user. Only the
            // device-specific WireGuard grant applies.
            if (device.isWireGuardEnabled()) {
                return allowed(Reason.ALLOWED_NO_ASSIGNED_USER, assignedUserId, false);
            }
            return denied(Reason.DEVICE_DISABLED, assignedUserId, false);
        }
        // A real assigned user and the individual device are independent
        // grants. Either grant is sufficient; both off means denied.
        if (device.isWireGuardEnabled() || assignedUser.isWireGuardEnabled()) {
            return allowed(Reason.ALLOWED, assignedUserId, true);
        }
        return denied(Reason.DEVICE_DISABLED, assignedUserId, true);
    }

    public boolean isDevicePolicyAllowed(Device device) {
        return evaluateDevicePolicy(device).isAllowed();
    }

    private static Decision allowed(Reason reason, Integer assignedUserId,
                                    boolean userPermissionRequired) {
        return new Decision(true, reason, assignedUserId, userPermissionRequired);
    }

    private static Decision denied(Reason reason, Integer assignedUserId,
                                   boolean userPermissionRequired) {
        return new Decision(false, reason, assignedUserId, userPermissionRequired);
    }
}
