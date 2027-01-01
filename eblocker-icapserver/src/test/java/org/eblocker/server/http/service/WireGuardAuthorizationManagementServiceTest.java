package org.eblocker.server.http.service;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.http.model.WireGuardAuthorizationOverviewView;
import org.eblocker.server.http.model.WireGuardAuthorizationView;
import org.eblocker.server.http.model.WireGuardPeerAuthorization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardAuthorizationManagementServiceTest {

    private DataSource dataSource;
    private DeviceService deviceService;
    private UserService userService;
    private WireGuardAuthorizationService authorizationService;
    private WireGuardAuthorizedRuntimePeerSelector runtimePeerSelector;
    private WireGuardPeerService peerService;
    private WireGuardServerControlService controlService;
    private NetworkStateMachine networkStateMachine;
    private WireGuardServerService serverService;
    private WireGuardAuthorizationManagementService service;
    private DeviceService.DeviceChangeListener listener;

    @BeforeEach
    void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        deviceService = Mockito.mock(DeviceService.class);
        userService = Mockito.mock(UserService.class);
        authorizationService = Mockito.mock(WireGuardAuthorizationService.class);
        runtimePeerSelector = Mockito.mock(WireGuardAuthorizedRuntimePeerSelector.class);
        peerService = Mockito.mock(WireGuardPeerService.class);
        controlService = Mockito.mock(WireGuardServerControlService.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        serverService = Mockito.mock(WireGuardServerService.class);
        service = new WireGuardAuthorizationManagementService(dataSource, deviceService, userService,
                authorizationService, runtimePeerSelector, peerService, controlService, networkStateMachine,
                serverService);
        ArgumentCaptor<DeviceService.DeviceChangeListener> captor =
                ArgumentCaptor.forClass(DeviceService.DeviceChangeListener.class);
        Mockito.verify(deviceService).addListener(captor.capture());
        listener = captor.getValue();
    }

    @Test
    void setDeviceAuthorizationPersistsAndReconcilesRuntime() {
        Device device = device("device:1", false);
        Mockito.when(deviceService.getDeviceById("device:1")).thenReturn(device);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Mockito.doAnswer(invocation -> {
            device.setWireGuardEnabled(invocation.getArgument(1));
            return null;
        }).when(deviceService).updateWireGuardAuthorization(device, true);

        assertTrue(service.setDeviceAuthorization("device:1", true));

        assertTrue(device.isWireGuardEnabled());
        Mockito.verify(deviceService).updateWireGuardAuthorization(device, true);
        Mockito.verify(peerService).reconcileAuthorizedRuntime();
        Mockito.verifyNoInteractions(controlService);
    }

    @Test
    void setDeviceAuthorizationUnknownDeviceReturnsFalse() {
        assertFalse(service.setDeviceAuthorization("device:missing", true));
        Mockito.verify(deviceService, Mockito.never())
                .updateWireGuardAuthorization(Mockito.any(), Mockito.anyBoolean());
        Mockito.verifyNoInteractions(peerService, controlService);
    }

    @Test
    void setDeviceAuthorizationSameValueStillReconciles() {
        Device device = device("device:1", true);
        Mockito.when(deviceService.getDeviceById("device:1")).thenReturn(device);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);

        assertTrue(service.setDeviceAuthorization("device:1", true));

        Mockito.verify(deviceService, Mockito.never()).updateWireGuardAuthorization(Mockito.any(), Mockito.anyBoolean());
        Mockito.verify(peerService).reconcileAuthorizedRuntime();
    }

    @Test
    void setDeviceAuthorizationPersistenceFailurePropagatesWithoutReconcile() {
        Device device = device("device:1", false);
        Mockito.when(deviceService.getDeviceById("device:1")).thenReturn(device);
        Mockito.doThrow(new IllegalStateException("persist failed"))
                .when(deviceService).updateWireGuardAuthorization(device, true);

        assertThrows(IllegalStateException.class, () -> service.setDeviceAuthorization("device:1", true));

        Mockito.verifyNoInteractions(peerService, controlService);
    }

    @Test
    void reconcileFailureStopsRuntimeFailClosed() {
        Device device = device("device:1", false);
        Mockito.when(deviceService.getDeviceById("device:1")).thenReturn(device);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Mockito.doAnswer(invocation -> {
            device.setWireGuardEnabled(invocation.getArgument(1));
            return null;
        }).when(deviceService).updateWireGuardAuthorization(device, true);
        Mockito.doThrow(new IllegalStateException("sync failed")).when(peerService).reconcileAuthorizedRuntime();

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.setDeviceAuthorization("device:1", true));

        assertTrue(exception.getMessage().contains("stopped fail-closed"));
        Mockito.verify(controlService).stop();
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(peerService).refreshPeerDnsMapping();
        Mockito.verify(serverService)
                .failClosedAfterAuthorizationReconcileFailure("authorization_reconcile_failed");
    }

    @Test
    void setUserAuthorizationPersistsAndReconcilesRuntime() {
        UserModule user = user(20, false, false);
        Mockito.when(userService.getUserById(20)).thenReturn(user);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Mockito.when(userService.setWireGuardEnabled(20, true)).thenAnswer(invocation -> {
            user.setWireGuardEnabled(true);
            return user;
        });

        assertTrue(service.setUserAuthorization(20, true));

        Mockito.verify(userService).setWireGuardEnabled(20, true);
        Mockito.verify(peerService).reconcileAuthorizedRuntime();
    }

    @Test
    void setUserAuthorizationRejectsSystemAndMissingUsers() {
        Mockito.when(userService.getUserById(10)).thenReturn(user(10, true, false));
        Mockito.when(userService.getUserById(99)).thenReturn(null);

        assertThrows(IllegalArgumentException.class, () -> service.setUserAuthorization(10, true));
        assertThrows(IllegalArgumentException.class, () -> service.setUserAuthorization(99, true));

        Mockito.verify(userService, Mockito.never()).setWireGuardEnabled(Mockito.anyInt(), Mockito.anyBoolean());
        Mockito.verifyNoInteractions(peerService);
    }

    @Test
    void whenServerDisabledOnlyDnsMappingIsRefreshed() {
        Device device = device("device:1", false);
        Mockito.when(deviceService.getDeviceById("device:1")).thenReturn(device);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(false);
        Mockito.doAnswer(invocation -> {
            device.setWireGuardEnabled(invocation.getArgument(1));
            return null;
        }).when(deviceService).updateWireGuardAuthorization(device, true);

        assertTrue(service.setDeviceAuthorization("device:1", true));

        Mockito.verify(peerService).refreshPeerDnsMapping();
        Mockito.verify(peerService, Mockito.never()).reconcileAuthorizedRuntime();
        Mockito.verifyNoInteractions(controlService, networkStateMachine);
    }

    @Test
    void deviceListenerIgnoresNonPolicyChangesAndReconcilesPolicyChanges() {
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Device device = device("device:1", false);
        listener.onChange(device);
        Mockito.verify(peerService, Mockito.times(1)).reconcileAuthorizedRuntime();

        device.setIpAddresses(List.of(org.eblocker.server.common.data.IpAddress.parse("192.168.1.20")));
        listener.onChange(device);
        Mockito.verify(peerService, Mockito.times(1)).reconcileAuthorizedRuntime();

        device.setWireGuardEnabled(true);
        listener.onChange(device);
        Mockito.verify(peerService, Mockito.times(2)).reconcileAuthorizedRuntime();
    }

    @Test
    void deviceDeleteAndResetTriggerReconciliation() {
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Device device = device("device:1", true);
        listener.onDelete(device);
        listener.onReset(device);
        Mockito.verify(peerService, Mockito.times(2)).reconcileAuthorizedRuntime();
    }

    @Test
    void getDeviceAuthorizationUsesGlobalSnapshotAndDecisionMetadata() {
        Device device = device("device:1", true);
        device.setDefaultSystemUser(10);
        device.setAssignedUser(10);
        device.setOperatingUser(10);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Mockito.when(deviceService.getDeviceById("device:1")).thenReturn(device);
        Mockito.when(userService.getUserById(10)).thenReturn(user(10, true, false));
        org.eblocker.server.common.data.Device systemDevice = device;
        systemDevice.setWireGuardEnabled(true);
        WireGuardAuthorizationService realAuth = new WireGuardAuthorizationService(dataSource, userService);
        WireGuardAuthorizationManagementService realService = new WireGuardAuthorizationManagementService(
                dataSource, deviceService, userService, realAuth, runtimePeerSelector,
                peerService, controlService, networkStateMachine, serverService);
        Mockito.when(deviceService.getDevices(true)).thenReturn(List.of(device));

        WireGuardAuthorizationOverviewView overview = realService.getDeviceAuthorizations();
        assertTrue(overview.isGlobalEnabled());
        assertEquals(1, overview.getDevices().size());
        WireGuardAuthorizationView view = overview.getDevices().get(0);
        assertTrue(view.isAllowed());
        assertEquals("ALLOWED_NO_ASSIGNED_USER", view.getReason());
        assertEquals("device:1", view.getDeviceId());
        assertTrue(view.isDeviceWireGuardEnabled());
        assertNotNull(realService.getDeviceAuthorization("device:1"));
        assertNull(realService.getDeviceAuthorization("device:missing"));
    }

    @Test
    void getPeerAuthorizationDelegatesToSelector() {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(1);
        WireGuardPeerAuthorization authorization = WireGuardPeerAuthorization.unbound(peer);
        Mockito.when(runtimePeerSelector.evaluate(peer)).thenReturn(authorization);
        assertEquals(authorization, service.getPeerAuthorization(peer));
    }

    private Device device(String id, boolean wireGuardEnabled) {
        Device device = new Device();
        device.setId(id);
        device.setDefaultSystemUser(10);
        device.setAssignedUser(10);
        device.setOperatingUser(10);
        device.setWireGuardEnabled(wireGuardEnabled);
        return device;
    }

    private UserModule user(int id, boolean system, boolean wireGuardEnabled) {
        UserModule user = new UserModule(id, 1, "user-" + id, "USER_NAME", null, null,
                system, null, null, null, null, null);
        user.setWireGuardEnabled(wireGuardEnabled);
        return user;
    }
}
