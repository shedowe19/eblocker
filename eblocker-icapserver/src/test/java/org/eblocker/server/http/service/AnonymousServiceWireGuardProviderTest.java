package org.eblocker.server.http.service;

import com.google.inject.Provider;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.openvpn.VpnProfile;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AnonymousServiceWireGuardProviderTest {

    private DeviceService deviceService;
    private OpenVpnService openVpnService;
    private TorController torController;
    private NetworkStateMachine networkStateMachine;
    private WireGuardProviderService providerService;
    private AnonymousService anonymousService;

    @BeforeEach
    void setUp() {
        deviceService = Mockito.mock(DeviceService.class);
        openVpnService = Mockito.mock(OpenVpnService.class);
        torController = Mockito.mock(TorController.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        providerService = Mockito.mock(WireGuardProviderService.class);
        Provider<WireGuardProviderService> provider = () -> providerService;
        anonymousService = new AnonymousService(deviceService, openVpnService, torController,
                networkStateMachine, provider);
    }

    @Test
    void enableTorRemovesDeviceFromWireGuardProviderProfiles() {
        Device device = new Device();
        device.setId("dev1");
        anonymousService.enableTor(device);
        verify(providerService).removeDeviceFromAllProfiles("dev1");
        verify(torController).addDeviceUsingTor(device);
        verify(deviceService).updateDevice(device);
        verify(networkStateMachine).deviceStateChanged(device);
    }

    @Test
    void enableVpnRemovesDeviceFromWireGuardProviderProfiles() {
        Device device = new Device();
        device.setId("dev2");
        VpnProfile profile = Mockito.mock(VpnProfile.class);
        Mockito.when(profile.getId()).thenReturn(3);
        anonymousService.enableVpn(device, profile);
        verify(providerService).removeDeviceFromAllProfiles("dev2");
        verify(openVpnService).routeClientThroughVpnTunnel(device, profile);
        verify(deviceService).updateDevice(device);
        verify(networkStateMachine).deviceStateChanged(device);
    }

    @Test
    void disablePathsDoNotTouchProviderProfiles() {
        Device device = new Device();
        device.setId("dev3");
        anonymousService.disableTor(device);
        anonymousService.disableVpn(device);
        verifyNoInteractions(providerService);
    }
}
