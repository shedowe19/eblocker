package org.eblocker.server.http.service;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.http.model.WireGuardPeerAuthorization;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardAuthorizedRuntimePeerSelectorTest {

    @Test
    void keepsAllowedAndUnboundPeersAndDeniesUnavailablePolicy() {
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        WireGuardAuthorizationService authorizationService = Mockito.mock(WireGuardAuthorizationService.class);
        WireGuardAuthorizedRuntimePeerSelector selector =
                new WireGuardAuthorizedRuntimePeerSelector(deviceService, authorizationService);

        WireGuardPeer allowed = peer(1, "device:allowed");
        WireGuardPeer denied = peer(2, "device:denied");
        WireGuardPeer missing = peer(3, "device:missing");
        WireGuardPeer unbound = peer(4, null);
        WireGuardPeer blankBound = peer(5, "   ");

        Device allowedDevice = device("device:allowed");
        Device deniedDevice = device("device:denied");
        Mockito.when(deviceService.getDeviceById("device:allowed")).thenReturn(allowedDevice);
        Mockito.when(deviceService.getDeviceById("device:denied")).thenReturn(deniedDevice);
        WireGuardAuthorizationService.Decision allowedDecision = allowedDecision();
        WireGuardAuthorizationService.Decision deniedDecision = deniedDecision();
        Mockito.when(authorizationService.evaluateDevicePolicy(allowedDevice))
                .thenReturn(allowedDecision);
        Mockito.when(authorizationService.evaluateDevicePolicy(deniedDevice))
                .thenReturn(deniedDecision);

        List<WireGuardPeer> result = selector.select(Arrays.asList(
                allowed, denied, missing, unbound, blankBound, null));

        assertEquals(List.of(allowed, unbound, blankBound), result);
        assertTrue(selector.isAuthorized(allowed));
        assertFalse(selector.isAuthorized(denied));
        WireGuardPeerAuthorization missingAuth = selector.evaluate(missing);
        assertFalse(missingAuth.isAuthorized());
        assertEquals("DEVICE_NOT_FOUND", missingAuth.getReason());
        WireGuardPeerAuthorization unboundAuth = selector.evaluate(unbound);
        assertTrue(unboundAuth.isAuthorized());
        assertEquals(WireGuardPeerAuthorization.REASON_UNBOUND, unboundAuth.getReason());
        assertEquals("device:allowed", selector.evaluate(allowed).getDeviceId());
        assertEquals(Integer.valueOf(10), selector.evaluate(allowed).getAssignedUserId());
    }

    @Test
    void nullInputReturnsEmptyList() {
        WireGuardAuthorizedRuntimePeerSelector selector =
                new WireGuardAuthorizedRuntimePeerSelector(
                        Mockito.mock(DeviceService.class),
                        Mockito.mock(WireGuardAuthorizationService.class));
        assertTrue(selector.select(null).isEmpty());
    }

    private Device device(String id) {
        Device device = new Device();
        device.setId(id);
        return device;
    }

    private WireGuardPeer peer(int id, String deviceId) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(id);
        peer.setDeviceId(deviceId);
        return peer;
    }

    private WireGuardAuthorizationService.Decision allowedDecision() {
        Device device = new Device();
        device.setDefaultSystemUser(10);
        device.setAssignedUser(10);
        device.setWireGuardEnabled(true);
        DataSourceStub stub = new DataSourceStub(device);
        return stub.decision();
    }

    private WireGuardAuthorizationService.Decision deniedDecision() {
        Device device = new Device();
        device.setDefaultSystemUser(10);
        device.setAssignedUser(10);
        device.setWireGuardEnabled(false);
        DataSourceStub stub = new DataSourceStub(device);
        return stub.decision();
    }

    private static final class DataSourceStub {
        private final Device device;

        private DataSourceStub(Device device) {
            this.device = device;
        }

        private WireGuardAuthorizationService.Decision decision() {
            org.eblocker.server.common.data.DataSource dataSource =
                    Mockito.mock(org.eblocker.server.common.data.DataSource.class);
            UserService userService = Mockito.mock(UserService.class);
            org.eblocker.server.common.data.UserModule systemUser =
                    new org.eblocker.server.common.data.UserModule(10, 1, "system", "SYSTEM",
                            null, null, true, null, null, null, null, null);
            Mockito.when(userService.getUserById(10)).thenReturn(systemUser);
            return new WireGuardAuthorizationService(dataSource, userService)
                    .evaluateDevicePolicy(device);
        }
    }
}
