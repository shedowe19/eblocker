/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.eblocker.server.common.network.unix.firewall;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.http.service.ParentalControlAccessRestrictionsService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Set;

class IpAddressFilterTest {

    @Test
    void disabledDeviceMacsIncludeInactiveDevicesButSkipNullMacs() {
        Device disabledWithIp = device("66778899aabb", false, true, "2a00:1111::1");
        Device disabledWithoutIp = device("66778899aacc", false, false, null);
        Device disabledWithoutMac = new Device();
        disabledWithoutMac.setEnabled(false);
        Device enabled = device("001122334455", true, true, "2a00:1111::2");
        enabled.setSslEnabled(true);

        IpAddressFilter filter = new IpAddressFilter(
                Set.of(disabledWithIp, disabledWithoutIp, disabledWithoutMac, enabled),
                IpAddress::isIpv6,
                Mockito.mock(ParentalControlAccessRestrictionsService.class));

        Assertions.assertEquals(
                List.of("66:77:88:99:aa:bb", "66:77:88:99:aa:cc"),
                filter.getDisabledDevicesMacs().stream().sorted().toList());
        Assertions.assertEquals(List.of("2a00:1111::2"), filter.getSslEnabledDevicesIps());
    }

    private Device device(String macHex, boolean enabled, boolean withIp, String ip6) {
        Device device = new Device();
        device.setId(Device.ID_PREFIX + macHex);
        device.setEnabled(enabled);
        if (withIp) {
            device.setIpAddresses(List.of(Ip6Address.parse(ip6)));
        }
        return device;
    }
}
