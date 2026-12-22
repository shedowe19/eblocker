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
import org.eblocker.server.common.data.MacPrefix;
import org.eblocker.server.common.data.PendingDeviceNames;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class NamingServiceTest {
    private static final String SAMSUNG_MAC = "9c8306f4eb24";
    private static final String SAMSUNG_DEVICE_ID = "device:" + SAMSUNG_MAC;
    private static final String SAMSUNG_VENDOR = "Samsung Electronics Co.,Ltd";
    private static final String HOSTNAME = "S26-Ultra-von-Dominik";

    private DeviceService deviceService;
    private PendingDeviceNames pendingDeviceNames;
    private NamingService namingService;

    @BeforeEach
    public void setUp() {
        deviceService = Mockito.mock(DeviceService.class);
        pendingDeviceNames = new PendingDeviceNames();
        namingService = new NamingService(deviceService, pendingDeviceNames, new MacPrefix());
    }

    @Test
    public void testPendingHostnameForUnknownDevice() {
        when(deviceService.getDeviceById(SAMSUNG_DEVICE_ID)).thenReturn(null);

        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, HOSTNAME);

        Assertions.assertEquals(HOSTNAME, pendingDeviceNames.peek(SAMSUNG_DEVICE_ID));
        verify(deviceService, never()).updateDevice(Mockito.any());
    }

    @Test
    public void testRenameLegacyVendorNameUsingMacPrefix() {
        Device device = createDevice(SAMSUNG_DEVICE_ID, SAMSUNG_VENDOR + " (No. 2)", null, null);
        stubDevice(device);

        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, HOSTNAME);

        Assertions.assertEquals(HOSTNAME, device.getName());
        Assertions.assertEquals(Device.NameSource.DHCP, device.getNameSource());
        Assertions.assertNull(device.getVendor());
        verify(deviceService).updateDevice(device);
    }

    @Test
    public void testRenameLegacyVendorNameUsingDeviceVendor() {
        Device device = createDevice("device:001122334455", "Acme Devices, Inc. (No. 4)", null, "Acme Devices, Inc.");
        stubDevice(device);

        namingService.onHostnameReceived("device:001122334455", HOSTNAME);

        Assertions.assertEquals(HOSTNAME, device.getName());
        Assertions.assertEquals(Device.NameSource.DHCP, device.getNameSource());
        Assertions.assertEquals("Acme Devices, Inc.", device.getVendor());
        verify(deviceService).updateDevice(device);
    }

    @Test
    public void testRenameDeviceAndGermanDefaultNames() {
        Device device = createDevice("device:001122334455", "Device (No. 7)", null, null);
        stubDevice(device);
        namingService.onHostnameReceived("device:001122334455", HOSTNAME);
        Assertions.assertEquals(HOSTNAME, device.getName());
        verify(deviceService).updateDevice(device);

        Device germanDevice = createDevice("device:001122334456", "Gerät (No. 2)", Device.NameSource.DEFAULT, null);
        stubDevice(germanDevice);
        namingService.onHostnameReceived("device:001122334456", "Tablet");
        Assertions.assertEquals("Tablet", germanDevice.getName());
        verify(deviceService).updateDevice(germanDevice);
    }

    @Test
    public void testManualNameIsNeverOverwritten() {
        Device customName = createDevice(SAMSUNG_DEVICE_ID, "Mein Handy", Device.NameSource.MANUAL, SAMSUNG_VENDOR);
        stubDevice(customName);
        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, HOSTNAME);
        Assertions.assertEquals("Mein Handy", customName.getName());
        Assertions.assertEquals(Device.NameSource.MANUAL, customName.getNameSource());
        verify(deviceService, never()).updateDevice(Mockito.any());

        // Even a manual name that looks like a default name stays protected.
        Device manualDefaultName = createDevice(SAMSUNG_DEVICE_ID, SAMSUNG_VENDOR + " (No. 2)", Device.NameSource.MANUAL, SAMSUNG_VENDOR);
        stubDevice(manualDefaultName);
        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, HOSTNAME);
        Assertions.assertEquals(SAMSUNG_VENDOR + " (No. 2)", manualDefaultName.getName());
        verify(deviceService, never()).updateDevice(Mockito.any());
    }

    @Test
    public void testLegacyCustomNameIsNotOverwritten() {
        Device device = createDevice(SAMSUNG_DEVICE_ID, "Mein Handy", null, SAMSUNG_VENDOR);
        stubDevice(device);

        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, HOSTNAME);

        Assertions.assertEquals("Mein Handy", device.getName());
        Assertions.assertNull(device.getNameSource());
        verify(deviceService, never()).updateDevice(Mockito.any());
    }

    @Test
    public void testDevicesNamedByDhcpAreNotRenamedAgain() {
        Device device = createDevice(SAMSUNG_DEVICE_ID, HOSTNAME, Device.NameSource.DHCP, SAMSUNG_VENDOR);
        stubDevice(device);

        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, "Another Hostname");
        Assertions.assertEquals(HOSTNAME, device.getName());
        Assertions.assertEquals(Device.NameSource.DHCP, device.getNameSource());
        verify(deviceService, never()).updateDevice(Mockito.any());

        // Repeated packets are idempotent, too.
        Device autoDevice = createDevice(SAMSUNG_DEVICE_ID, SAMSUNG_VENDOR + " (No. 2)", null, SAMSUNG_VENDOR);
        stubDevice(autoDevice);
        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, HOSTNAME);
        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, HOSTNAME);
        Assertions.assertEquals(HOSTNAME, autoDevice.getName());
        verify(deviceService, Mockito.times(1)).updateDevice(autoDevice);
    }

    @Test
    public void testDuplicateHostnameGetsSuffixWithoutRenamingOthers() {
        Device existing = createDevice("device:001122334401", "Phone", Device.NameSource.DHCP, null);
        Device existing2 = createDevice("device:001122334402", "Phone (2)", Device.NameSource.DHCP, null);
        Device target = createDevice(SAMSUNG_DEVICE_ID, SAMSUNG_VENDOR + " (No. 2)", null, SAMSUNG_VENDOR);
        stubDevice(target);
        when(deviceService.getDevices(false)).thenReturn(Arrays.asList(existing, existing2, target));

        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, "Phone");

        Assertions.assertEquals("Phone (3)", target.getName());
        Assertions.assertEquals(Device.NameSource.DHCP, target.getNameSource());
        Assertions.assertEquals("Phone", existing.getName());
        Assertions.assertEquals("Phone (2)", existing2.getName());
        verify(deviceService).updateDevice(target);
        verify(deviceService, never()).updateDevice(existing);
        verify(deviceService, never()).updateDevice(existing2);
    }

    @Test
    public void testEmptyHostnamesAreIgnored() {
        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, " ");
        namingService.onHostnameReceived(SAMSUNG_DEVICE_ID, null);
        Assertions.assertNull(pendingDeviceNames.peek(SAMSUNG_DEVICE_ID));
        verify(deviceService, never()).getDeviceById(Mockito.anyString());
    }

    private void stubDevice(Device device) {
        when(deviceService.getDeviceById(device.getId())).thenReturn(device);
        when(deviceService.getDevices(false)).thenReturn(Collections.singletonList(device));
    }

    private Device createDevice(String id, String name, Device.NameSource nameSource, String vendor) {
        Device device = new Device();
        device.setId(id);
        device.setName(name);
        device.setNameSource(nameSource);
        device.setVendor(vendor);
        return device;
    }
}
