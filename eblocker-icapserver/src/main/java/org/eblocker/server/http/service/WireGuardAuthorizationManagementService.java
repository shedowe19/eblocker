package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.http.model.WireGuardAuthorizationOverviewView;
import org.eblocker.server.http.model.WireGuardAuthorizationView;
import org.eblocker.server.http.model.WireGuardPeerAuthorization;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Persists WireGuard device/user authorization changes and immediately
 * reconciles runtime wg0 peers, IPv4+IPv6 firewall rules and DNS mapping.
 *
 * Persistent authorization is the source of truth. If runtime reconciliation
 * fails while WireGuard is globally enabled, the runtime server is stopped
 * fail-closed and WireGuardServerService transitions to a consistent AUS/
 * disabled state with lastError=authorization_reconcile_failed instead of
 * rolling a revocation back to an allowed state.
 */
@Singleton
public class WireGuardAuthorizationManagementService {

    public static final String AUTHORIZATION_RECONCILE_FAILED = "authorization_reconcile_failed";

    private final DataSource dataSource;
    private final DeviceService deviceService;
    private final UserService userService;
    private final WireGuardAuthorizationService authorizationService;
    private final WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector;
    // Also the coordination monitor used by WireGuardPeerService/ServerService.
    private final WireGuardPeerService peerService;
    private final WireGuardServerControlService controlService;
    private final NetworkStateMachine networkStateMachine;
    private final WireGuardServerService serverService;

    /**
     * Last observed facts that can change effective WireGuard device policy.
     * DeviceService.onChange() is broader and also reports operational
     * changes such as newly learned IP addresses.
     */
    private final Map<String, DevicePolicyState> devicePolicyStates = new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> suppressListenerReconcile = ThreadLocal.withInitial(() -> false);

    @Inject
    public WireGuardAuthorizationManagementService(DataSource dataSource,
                                                   DeviceService deviceService,
                                                   UserService userService,
                                                   WireGuardAuthorizationService authorizationService,
                                                   WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector,
                                                   WireGuardPeerService peerService,
                                                   WireGuardServerControlService controlService,
                                                   NetworkStateMachine networkStateMachine,
                                                   WireGuardServerService serverService) {
        this.dataSource = dataSource;
        this.deviceService = deviceService;
        this.userService = userService;
        this.authorizationService = authorizationService;
        this.runtimePeerSelector = runtimePeerSelector;
        this.peerService = peerService;
        this.controlService = controlService;
        this.networkStateMachine = networkStateMachine;
        this.serverService = serverService;

        this.deviceService.addListener(new DeviceService.DeviceChangeListener() {
            @Override
            public void onChange(Device device) {
                if (Boolean.TRUE.equals(suppressListenerReconcile.get())) {
                    return;
                }
                if (devicePolicyChanged(device)) {
                    reconcileDeviceChange();
                }
            }

            @Override
            public void onDelete(Device device) {
                forgetDevicePolicyState(device);
                if (!Boolean.TRUE.equals(suppressListenerReconcile.get())) {
                    reconcileDeviceChange();
                }
            }

            @Override
            public void onReset(Device device) {
                // onReset precedes replacement persistence/cache publication.
                // Force the following onChange to project the saved replacement.
                forgetDevicePolicyState(device);
                if (!Boolean.TRUE.equals(suppressListenerReconcile.get())) {
                    reconcileDeviceChange();
                }
            }
        });
    }

    public WireGuardAuthorizationManagementService(DataSource dataSource,
                                                   DeviceService deviceService,
                                                   UserService userService,
                                                   WireGuardAuthorizationService authorizationService,
                                                   WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector,
                                                   WireGuardPeerService peerService,
                                                   WireGuardServerControlService controlService,
                                                   NetworkStateMachine networkStateMachine) {
        this(dataSource, deviceService, userService, authorizationService, runtimePeerSelector,
                peerService, controlService, networkStateMachine, null);
    }

    public WireGuardAuthorizationOverviewView getDeviceAuthorizations() {
        boolean globalEnabled = dataSource.getWireGuardServerState();
        java.util.Collection<Device> currentDevices = deviceService.getDevices(true);
        List<Device> devices = currentDevices == null
                ? new ArrayList<>() : new ArrayList<>(currentDevices);
        List<WireGuardAuthorizationView> views = devices.stream()
                .filter(device -> device != null && device.getId() != null)
                .sorted(Comparator.comparing(Device::getId))
                .map(device -> toAuthorizationView(device, globalEnabled))
                .collect(Collectors.toList());
        return new WireGuardAuthorizationOverviewView(globalEnabled, views);
    }

    public WireGuardAuthorizationView getDeviceAuthorization(String deviceId) {
        Device device = deviceService.getDeviceById(deviceId);
        if (device == null) {
            return null;
        }
        return toAuthorizationView(device, dataSource.getWireGuardServerState());
    }

    public WireGuardPeerAuthorization getPeerAuthorization(WireGuardPeer peer) {
        return runtimePeerSelector == null ? null : runtimePeerSelector.evaluate(peer);
    }

    private WireGuardAuthorizationView toAuthorizationView(Device device, boolean globalEnabled) {
        WireGuardAuthorizationService.Decision decision = authorizationService.evaluate(device, globalEnabled);
        UserModule assignedUser = userService.getUserById(device.getAssignedUser());
        return WireGuardAuthorizationView.from(device, assignedUser, globalEnabled, decision);
    }

    public boolean setDeviceAuthorization(String deviceId, boolean enabled) {
        ReconcileFailure failure = null;
        synchronized (peerService) {
            Device device = deviceService.getDeviceById(deviceId);
            if (device == null) {
                return false;
            }
            if (device.isWireGuardEnabled() != enabled) {
                boolean previousSuppress = Boolean.TRUE.equals(suppressListenerReconcile.get());
                suppressListenerReconcile.set(true);
                try {
                    deviceService.updateWireGuardAuthorization(device, enabled);
                } finally {
                    suppressListenerReconcile.set(previousSuppress);
                }
            }
            failure = reconcileRuntimeIfEnabledLocked();
        }
        if (failure != null) {
            throw failClosed(failure.cause);
        }
        return true;
    }

    public boolean setUserAuthorization(int userId, boolean enabled) {
        ReconcileFailure failure = null;
        synchronized (peerService) {
            UserModule user = userService.getUserById(userId);
            if (user == null) {
                throw new IllegalArgumentException("WireGuard user not found.");
            }
            if (user.isSystem()) {
                throw new IllegalArgumentException(
                        "WireGuard user authorization does not apply to built-in system users.");
            }
            if (user.isWireGuardEnabled() != enabled) {
                userService.setWireGuardEnabled(userId, enabled);
            }
            failure = reconcileRuntimeIfEnabledLocked();
        }
        if (failure != null) {
            throw failClosed(failure.cause);
        }
        return enabled;
    }

    private boolean devicePolicyChanged(Device device) {
        if (device == null || device.getId() == null) {
            return true;
        }
        DevicePolicyState current = DevicePolicyState.from(device);
        DevicePolicyState previous = devicePolicyStates.put(device.getId(), current);
        // The first observation is intentionally relevant once. This keeps
        // authorization fail-closed without constructor-time persistence reads.
        return previous == null || !previous.samePolicyAs(current);
    }

    private void forgetDevicePolicyState(Device device) {
        if (device == null || device.getId() == null) {
            return;
        }
        devicePolicyStates.remove(device.getId());
    }

    /**
     * Called from the DeviceService listener. DeviceService holds the shared
     * peer monitor across policy persistence and listener notification; if
     * this thread still holds that monitor after the reconciliation block,
     * defer the server fail-closed transition to DeviceService (which runs it
     * after releasing the monitor, preserving server -> peer lock order).
     * Legacy/direct listener invocations without the outer monitor handle it
     * immediately here.
     */
    private void reconcileDeviceChange() {
        ReconcileFailure failure;
        synchronized (peerService) {
            failure = reconcileRuntimeIfEnabledLocked();
        }
        if (failure != null) {
            if (Thread.holdsLock(peerService)) {
                throw new WireGuardReconcileException(
                        "WireGuard authorization was persisted, but runtime reconciliation failed. WireGuard runtime was stopped fail-closed.",
                        failure.cause);
            }
            throw failClosed(failure.cause);
        }
    }

    /**
     * Must be called while holding the peerService monitor (the same monitor
     * WireGuardServerService holds across peer reconcile, wg0 start and
     * serverState=true, preventing a revocation from racing server start).
     */
    private ReconcileFailure reconcileRuntimeIfEnabledLocked() {
        if (!dataSource.getWireGuardServerState()) {
            try {
                peerService.refreshPeerDnsMapping();
            } catch (RuntimeException dnsException) {
                throw new IllegalStateException(
                        "WireGuard authorization was persisted, but the DNS peer mapping could not be refreshed.",
                        dnsException);
            }
            return null;
        }
        try {
            peerService.reconcileAuthorizedRuntime();
            return null;
        } catch (RuntimeException reconcileException) {
            stopRuntimeFailClosedLocked(reconcileException);
            return new ReconcileFailure(reconcileException);
        }
    }

    private void stopRuntimeFailClosedLocked(RuntimeException originalException) {
        if (controlService != null) {
            try {
                controlService.stop();
            } catch (RuntimeException stopException) {
                if (stopException != originalException) {
                    originalException.addSuppressed(stopException);
                }
            }
        }
        try {
            networkStateMachine.updateFirewall();
        } catch (RuntimeException firewallException) {
            if (firewallException != originalException) {
                originalException.addSuppressed(firewallException);
            }
        }
        try {
            peerService.refreshPeerDnsMapping();
        } catch (RuntimeException dnsException) {
            if (dnsException != originalException) {
                originalException.addSuppressed(dnsException);
            }
        }
    }

    /**
     * Called outside the peerService monitor: failClosedServerState acquires
     * the server monitor then the peerService monitor (server -> peer lock
     * order), so it must not run while this thread still holds peerService.
     */
    private IllegalStateException failClosed(RuntimeException cause) {
        if (serverService != null) {
            serverService.failClosedAfterAuthorizationReconcileFailure(AUTHORIZATION_RECONCILE_FAILED);
        } else {
            stopRuntimeFailClosedLocked(cause);
        }
        return new IllegalStateException(
                "WireGuard authorization was persisted, but runtime reconciliation failed. WireGuard runtime was stopped fail-closed.",
                cause);
    }

    private static final class ReconcileFailure {
        private final RuntimeException cause;

        private ReconcileFailure(RuntimeException cause) {
            this.cause = cause;
        }
    }

    private static final class DevicePolicyState {
        private final boolean wireGuardEnabled;
        private final int assignedUser;

        private DevicePolicyState(boolean wireGuardEnabled, int assignedUser) {
            this.wireGuardEnabled = wireGuardEnabled;
            this.assignedUser = assignedUser;
        }

        private static DevicePolicyState from(Device device) {
            return new DevicePolicyState(device.isWireGuardEnabled(), device.getAssignedUser());
        }

        private boolean samePolicyAs(DevicePolicyState other) {
            return other != null
                    && wireGuardEnabled == other.wireGuardEnabled
                    && assignedUser == other.assignedUser;
        }
    }
}
