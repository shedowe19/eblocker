/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.network;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.service.FeatureToggleRouter;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NeighborDeviceResolverTest {
    private static final String MAC = "6c:1f:f7:1f:71:eb";
    private static final String DEVICE_ID = "device:6c1ff71f71eb";
    private static final Ip6Address TEMP_IP = Ip6Address.parse("2a0d:3344:1500:81a0:fc7a:dcee:d8d2:5d0");

    private DeviceService deviceService;
    private DeviceIpUpdater deviceIpUpdater;
    private NeighborTable neighborTable;
    private FeatureToggleRouter featureToggleRouter;
    private NeighborDeviceResolver resolver;

    @BeforeEach
    void setUp() {
        deviceService = Mockito.mock(DeviceService.class);
        deviceIpUpdater = Mockito.mock(DeviceIpUpdater.class);
        neighborTable = Mockito.mock(NeighborTable.class);
        featureToggleRouter = Mockito.mock(FeatureToggleRouter.class);
        when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        resolver = new NeighborDeviceResolver(deviceService, deviceIpUpdater, neighborTable, featureToggleRouter);
    }

    @Test
    void returnsKnownDeviceWithoutNeighborLookup() {
        Device device = new Device();
        device.setId(DEVICE_ID);
        when(deviceService.getDeviceByIp(TEMP_IP)).thenReturn(device);

        assertSame(device, resolver.findOrLearnDevice(TEMP_IP));
        verifyNoInteractions(neighborTable, deviceIpUpdater);
    }

    @Test
    void doesNotResolveUnknownIpv4AddressFromNeighborTable() {
        Ip4Address ip = Ip4Address.parse("192.168.50.204");
        assertNull(resolver.findOrLearnDevice(ip));
        verifyNoInteractions(neighborTable, deviceIpUpdater);
    }

    @Test
    void learnsTemporaryIpv6AddressForExistingDeviceFromNeighborTable() {
        Device device = new Device();
        device.setId(DEVICE_ID);
        AtomicBoolean learned = new AtomicBoolean();
        when(deviceService.getDeviceByIp(TEMP_IP)).thenAnswer(invocation -> learned.get() ? device : null);
        when(neighborTable.findHardwareAddress(TEMP_IP)).thenReturn(Optional.of(MAC));
        when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(device);
        Mockito.doAnswer(invocation -> {
            learned.set(true);
            return null;
        }).when(deviceIpUpdater).refresh(DEVICE_ID, TEMP_IP);

        assertSame(device, resolver.findOrLearnDevice(TEMP_IP));
        verify(deviceIpUpdater).refresh(DEVICE_ID, TEMP_IP);
    }

    @Test
    void normalizesMacAddressFromNeighborTable() {
        Device device = new Device();
        device.setId(DEVICE_ID);
        AtomicBoolean learned = new AtomicBoolean();
        when(deviceService.getDeviceByIp(TEMP_IP)).thenAnswer(invocation -> learned.get() ? device : null);
        when(neighborTable.findHardwareAddress(TEMP_IP)).thenReturn(Optional.of("6C:1F:F7:1F:71:EB"));
        when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(device);
        Mockito.doAnswer(invocation -> {
            learned.set(true);
            return null;
        }).when(deviceIpUpdater).refresh(DEVICE_ID, TEMP_IP);

        assertSame(device, resolver.findOrLearnDevice(TEMP_IP));
        verify(deviceIpUpdater).refresh(DEVICE_ID, TEMP_IP);
    }

    @Test
    void doesNotCreateDeviceForUnknownNeighborMac() {
        when(neighborTable.findHardwareAddress(TEMP_IP)).thenReturn(Optional.of(MAC));
        when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(null);

        assertNull(resolver.findOrLearnDevice(TEMP_IP));
        verify(deviceIpUpdater, never()).refresh(any(), any());
    }

    @Test
    void doesNotLearnIpForGatewayOrEblockerDevice() {
        Device gateway = new Device();
        gateway.setId(DEVICE_ID);
        gateway.setIsGateway(true);
        when(neighborTable.findHardwareAddress(TEMP_IP)).thenReturn(Optional.of(MAC));
        when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(gateway);
        assertNull(resolver.findOrLearnDevice(TEMP_IP));

        Device eblocker = new Device();
        eblocker.setId(DEVICE_ID);
        eblocker.setIsEblocker(true);
        when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(eblocker);
        assertNull(resolver.findOrLearnDevice(TEMP_IP));

        verify(deviceIpUpdater, never()).refresh(any(), any());
    }

    @Test
    void doesNotLookupWhenIpv6FeatureIsDisabled() {
        when(featureToggleRouter.isIp6Enabled()).thenReturn(false);
        assertNull(resolver.findOrLearnDevice(TEMP_IP));
        verifyNoInteractions(neighborTable, deviceIpUpdater);
    }

    @Test
    void doesNotLearnWhenNeighborIsUnknown() {
        when(neighborTable.findHardwareAddress(TEMP_IP)).thenReturn(Optional.empty());
        assertNull(resolver.findOrLearnDevice(TEMP_IP));
        verifyNoInteractions(deviceIpUpdater);
    }
}
