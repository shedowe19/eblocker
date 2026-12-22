/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.data;

import org.eblocker.server.http.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.any;

public class DeviceFactoryTest {
    private DeviceFactory deviceFactory;
    private DataSource dataSource;
    private UserService userService;
    private MacPrefix macPrefix;
    private PendingDeviceNames pendingDeviceNames;

    @BeforeEach
    public void setUp() throws IOException {
        // Mock DataSource
        dataSource = Mockito.mock(DataSource.class);
        userService = Mockito.mock(UserService.class);
        macPrefix = new MacPrefix();
        pendingDeviceNames = new PendingDeviceNames();

        Language lang = new Language("de", "German");
        UserModule user = new UserModule(123456, null, null, null, null, null, true, null, null, null, null, null);

        Mockito.when(dataSource.getCurrentLanguage()).thenReturn(lang);
        Mockito.when(userService.createDefaultSystemUser(any())).thenReturn(user);
        Mockito.when(dataSource.getDevices()).thenReturn(new HashSet<>());
        deviceFactory = new DeviceFactory(dataSource, macPrefix, pendingDeviceNames);
    }

    @AfterEach
    public void tearDown() {

    }

    @Test
    public void testCreateDeviceWithAutoEnabling() {
        createDeviceAndAssert(true);
    }

    @Test
    public void testCreateDeviceWithoutAutoEnabling() {
        createDeviceAndAssert(false);
    }

    private void createDeviceAndAssert(boolean enableNewDevices) {
        Mockito.when(dataSource.isAutoEnableNewDevices()).thenReturn(enableNewDevices);
        String deviceId = "dev:00:11:22:33:44:55";
        List<IpAddress> ipAddresses = new ArrayList<>();
        ipAddresses.add(IpAddress.parse("1.2.3.4"));
        ipAddresses.add(IpAddress.parse("4.3.2.1"));
        boolean fixed = false;
        Device device = deviceFactory.createDevice(deviceId, ipAddresses, fixed);
        Assertions.assertEquals(deviceId, device.getId());
        Assertions.assertEquals(ipAddresses, device.getIpAddresses());
        Assertions.assertEquals(fixed, device.isIpAddressFixed());
        Assertions.assertEquals(enableNewDevices, device.isEnabled());
        Assertions.assertEquals(Device.NameSource.DEFAULT, device.getNameSource());
    }

    @Test
    public void testCreateNameForNewDevice() {
        Set<Device> existingDevices = new HashSet<>();
        Device devA = new Device();
        devA.setName("Dell Inc. (No. 1)");
        devA.setId("device:1866da463e1c");
        Device devB = new Device();
        devB.setName("Dell Inc. (No. 2)");
        devB.setId("device:1866da463e1d");
        Device devD = new Device();
        devD.setName("Dell Inc. (No. 4)");
        devD.setId("device:1866da463e1f");
        existingDevices.add(devA);
        existingDevices.add(devB);
        // The tested method is meant to find a name for a device C right in this gap...
        existingDevices.add(devD);
        // ...not after

        Mockito.when(dataSource.getDevices()).thenReturn(existingDevices);

        String nameForNewDevice = deviceFactory.createNameForNewDevice("1866da");
        String expectedName = "Dell Inc. (No. 3)";
        Assertions.assertEquals(expectedName, nameForNewDevice);
    }

    @Test
    public void testCreateDeviceConsumesPendingHostname() {
        String deviceId = "device:9c8306f4eb24";
        pendingDeviceNames.put(deviceId, "S26-Ultra-von-Dominik");

        Device device = deviceFactory.createDevice(deviceId, new ArrayList<>(), false);

        Assertions.assertEquals("S26-Ultra-von-Dominik", device.getName());
        Assertions.assertEquals(Device.NameSource.DHCP, device.getNameSource());
        Assertions.assertNull(pendingDeviceNames.peek(deviceId));

        // The pending hostname is consumed and no longer used for subsequent devices.
        Device secondDevice = deviceFactory.createDevice(deviceId, new ArrayList<>(), false);
        Assertions.assertEquals("Samsung Electronics Co.,Ltd (No. 1)", secondDevice.getName());
        Assertions.assertEquals(Device.NameSource.DEFAULT, secondDevice.getNameSource());
    }

    @Test
    public void testCreateDevicePendingHostnameIsMadeUnique() {
        Set<Device> existingDevices = new HashSet<>();
        Device existing = new Device();
        existing.setId("device:001122334455");
        existing.setName("Phone");
        existingDevices.add(existing);
        Mockito.when(dataSource.getDevices()).thenReturn(existingDevices);

        String deviceId = "device:9c8306f4eb24";
        pendingDeviceNames.put(deviceId, "Phone");
        Device device = deviceFactory.createDevice(deviceId, new ArrayList<>(), false);

        Assertions.assertEquals("Phone (2)", device.getName());
        Assertions.assertEquals(Device.NameSource.DHCP, device.getNameSource());
    }

    @Test
    public void testIsAutoGeneratedName() {
        Device device = new Device();
        device.setId("device:9c8306f4eb24");
        device.setName("Samsung Electronics Co.,Ltd (No. 2)");
        Assertions.assertTrue(deviceFactory.isAutoGeneratedName(device));

        device.setName("Mein Handy");
        Assertions.assertFalse(deviceFactory.isAutoGeneratedName(device));
    }
}
