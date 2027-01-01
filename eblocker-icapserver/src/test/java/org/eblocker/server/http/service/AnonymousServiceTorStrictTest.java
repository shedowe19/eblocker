package org.eblocker.server.http.service;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.openvpn.VpnProfile;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

class AnonymousServiceTorStrictTest {

    private DeviceService deviceService;
    private AnonymousService anonymousService;

    @BeforeEach
    void setUp() {
        deviceService = Mockito.mock(DeviceService.class);
        anonymousService = new AnonymousService(deviceService, Mockito.mock(OpenVpnService.class),
                Mockito.mock(TorController.class), Mockito.mock(NetworkStateMachine.class));
    }

    @Test
    void disableTorClearsStrictMode() {
        Device device = strictTorDevice();
        anonymousService.disableTor(device);
        assertFalse(device.isTorStrictMode());
        verify(deviceService).updateDevice(device);
    }

    @Test
    void enableVpnClearsStrictMode() {
        Device device = strictTorDevice();
        VpnProfile profile = Mockito.mock(VpnProfile.class);
        Mockito.when(profile.getId()).thenReturn(3);
        anonymousService.enableVpn(device, profile);
        assertFalse(device.isTorStrictMode());
        assertFalse(device.isRoutedThroughTor());
        verify(deviceService).updateDevice(device);
    }

    @Test
    void disableVpnAndDisableDevicePathKeepStrictFlagInactive() {
        Device device = strictTorDevice();
        anonymousService.disableVpn(device);
        assertTrue(device.isTorStrictMode(), "device disable path keeps flag inactive, does not clear it");
        assertFalse(device.isUseAnonymizationService());
        verify(deviceService).updateDevice(device);
    }

    private Device strictTorDevice() {
        Device device = new Device();
        device.setId("device:112233445566");
        device.setEnabled(true);
        device.setUseAnonymizationService(true);
        device.setRouteThroughTor(true);
        device.setTorStrictMode(true);
        return device;
    }
}
