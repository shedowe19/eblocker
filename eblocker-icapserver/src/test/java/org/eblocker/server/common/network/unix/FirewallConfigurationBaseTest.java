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
package org.eblocker.server.common.network.unix;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class FirewallConfigurationBaseTest {

    @Test
    public void deviceComparatorHandlesNullHardwareAddressesAndIds() {
        Device withoutMacB = createDevice("vpn:client-b");
        Device withMac = createDevice("device:00aabbccddee");
        Device withoutMacA = createDevice("vpn:client-a");
        Device withoutId = createDevice(null);

        Set<Device> devices = new TreeSet<>(FirewallConfigurationBase.deviceComparator());
        devices.add(withoutMacB);
        devices.add(withMac);
        devices.add(withoutId);
        devices.add(withoutMacA);

        List<String> ids = new ArrayList<>();
        devices.forEach(d -> ids.add(d.getId()));
        assertEquals(Arrays.asList(null, "vpn:client-a", "vpn:client-b", "device:00aabbccddee"), ids);
    }

    @Test
    public void openVpnClientComparatorHandlesNullIds() {
        OpenVpnClientState two = createClient(2);
        OpenVpnClientState withoutId = createClient(null);
        OpenVpnClientState one = createClient(1);

        Set<OpenVpnClientState> clients = new TreeSet<>(FirewallConfigurationBase.openVpnClientComparator());
        clients.add(two);
        clients.add(withoutId);
        clients.add(one);

        List<Integer> ids = new ArrayList<>();
        clients.forEach(c -> ids.add(c.getId()));
        assertEquals(Arrays.asList(null, 1, 2), ids);
    }

    private Device createDevice(String id) {
        Device device = new Device();
        device.setId(id);
        return device;
    }

    private OpenVpnClientState createClient(Integer id) {
        OpenVpnClientState client = new OpenVpnClientState();
        client.setId(id);
        return client;
    }
}
