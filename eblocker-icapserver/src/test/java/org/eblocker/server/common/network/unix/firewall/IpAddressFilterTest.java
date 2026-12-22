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

    @Test
    void enabledAndSslEnabledDeviceMacsExcludeDisabledGatewayEblockerAndNullMacs() {
        Device enabled = device("001122334455", true, true, "2a00:1111::2");
        enabled.setMalwareFilterEnabled(false);
        Device ssl = device("001122334466", true, true, "2a00:1111::3");
        ssl.setSslEnabled(true);
        ssl.setMalwareFilterEnabled(false);
        Device inactiveSsl = device("001122334467", true, false, null);
        inactiveSsl.setSslEnabled(true);
        inactiveSsl.setMalwareFilterEnabled(false);
        Device disabled = device("66778899aabb", false, true, "2a00:1111::4");
        disabled.setSslEnabled(true);
        disabled.setMalwareFilterEnabled(false);
        Device gateway = device("102030405060", true, true, "2a00:1111::5");
        gateway.setIsGateway(true);
        gateway.setSslEnabled(true);
        gateway.setMalwareFilterEnabled(false);
        Device eblocker = device("000102030405", true, true, "2a00:1111::6");
        eblocker.setIsEblocker(true);
        eblocker.setSslEnabled(true);
        eblocker.setMalwareFilterEnabled(false);
        Device malware = device("001122334477", true, true, "2a00:1111::7");
        malware.setMalwareFilterEnabled(true);
        Device tor = device("001122334488", true, true, "2a00:1111::8");
        tor.setMalwareFilterEnabled(false);
        tor.setUseAnonymizationService(true);
        tor.setRouteThroughTor(true);
        Device nullMac = new Device();
        nullMac.setEnabled(true);
        nullMac.setSslEnabled(true);
        nullMac.setMalwareFilterEnabled(true);
        nullMac.setUseAnonymizationService(true);
        nullMac.setRouteThroughTor(true);

        IpAddressFilter filter = new IpAddressFilter(
                Set.of(enabled, ssl, inactiveSsl, disabled, gateway, eblocker, malware, tor, nullMac),
                IpAddress::isIpv6,
                Mockito.mock(ParentalControlAccessRestrictionsService.class));

        Assertions.assertEquals(
                List.of("00:11:22:33:44:55", "00:11:22:33:44:66", "00:11:22:33:44:67", "00:11:22:33:44:77", "00:11:22:33:44:88"),
                filter.getEnabledDevicesMacs().stream().sorted().toList());
        Assertions.assertEquals(
                List.of("00:11:22:33:44:66", "00:11:22:33:44:67"),
                filter.getSslEnabledDevicesMacs().stream().sorted().toList());
        Assertions.assertEquals(
                List.of("00:11:22:33:44:77"),
                filter.getMalwareDevicesMacs().stream().sorted().toList());
        Assertions.assertEquals(
                List.of("00:11:22:33:44:88"),
                filter.getTorDevicesMacs().stream().sorted().toList());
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
