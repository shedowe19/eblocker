/*
 * Copyright 2023 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.network.unix.firewall;

import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Set;

public class TableGeneratorIp6Test extends TableGeneratorTestBase {
    protected final String anonVpnInterface = "tun0";
    private TableGeneratorIp6 generator;
    private final String eBlockerIp = "fe80::eb10";

    private final String prefixHome = "2a00:1111::/64";
    private final String disabledDevice = "2a00:1111::d15a:b1ed";
    private final String enabledDevice = "2a00:1111::ea:b1ed";
    private final String sslEnabledDevice = "2a00:1111::551:ea:b1ed";
    private final String torClientDevice = "2a00:1111::709";
    private final String torClientDeviceLocal = "fe80::709";
    private final String anonVpnWithIp6Device = "2a00:1111::a6";
    private final String anonVpnOnlyIp4Device = "2a00:1111::a4";
    private final String anonVpnWithIp6DeviceLocal = "fe80::a6";
    private final String anonVpnOnlyIp4DeviceLocal = "fe80::a4";
    private final String externalHost = "2a00:eeee::4321";

    private final String anonVpnWithIp6Interface = "tun0";
    private final String anonVpnOnlyIp4Interface = "tun1";
    private final int anonVpnWithIp6Route = 1;
    private final int anonVpnOnlyIp4Route = 2;
    private final String anonVpnWithIp6DeviceId = "anonVpnWithIp6DeviceId";
    private final String anonVpnOnlyIp4DeviceId = "anonVpnIp4OnlyDeviceId";
    private final String anonVpnWithIp6Gateway = "2000:23::1";

    private final String malwareIp6SetName = "malware6";
    @BeforeEach
    public void setUp() {
        generator = new TableGeneratorIp6(standardInterface, mobileVpnInterface, httpPort, httpsPort, proxyPort, proxyHTTPSPort, quicProxyPort, localDnsPort, malwareIp6SetName, torPort, torDnsPort, torMark);

        deviceIpFilter = Mockito.mock(IpAddressFilter.class);
        Mockito.when(deviceIpFilter.getEnabledDevicesIps()).thenReturn(List.of(enabledDevice, sslEnabledDevice, torClientDevice));
        Mockito.when(deviceIpFilter.getDisabledDevicesIps()).thenReturn(List.of(disabledDevice));
        Mockito.when(deviceIpFilter.getDisabledDevicesMacs()).thenReturn(List.of("02:25:60:00:00:10"));
        Mockito.when(deviceIpFilter.getSslEnabledDevicesIps()).thenReturn(List.of(sslEnabledDevice, torClientDevice));
        Mockito.when(deviceIpFilter.getDevicesIps(Set.of(anonVpnWithIp6DeviceId))).thenReturn(List.of(anonVpnWithIp6Device, anonVpnWithIp6DeviceLocal));
        Mockito.when(deviceIpFilter.getDevicesIps(Set.of(anonVpnOnlyIp4DeviceId))).thenReturn(List.of(anonVpnOnlyIp4Device, anonVpnOnlyIp4DeviceLocal));
        Mockito.when(deviceIpFilter.getTorDevicesIps()).thenReturn(List.of(torClientDevice, torClientDeviceLocal));

        anonVpnClients = Set.of(
                createAnonVpnClient(anonVpnWithIp6Interface, anonVpnWithIp6Route, anonVpnWithIp6DeviceId, anonVpnWithIp6Gateway),
                createAnonVpnClient(anonVpnOnlyIp4Interface, anonVpnOnlyIp4Route, anonVpnOnlyIp4DeviceId, null)
        );

        generator.setOwnIpAddress(eBlockerIp);
        generator.setSslEnabled(true);
        generator.setPrefixes(Set.of(prefixHome));

        createTablesAndSimulators(generator);
    }

    @Test
    public void testFilterForward() {
        // HTTP/3 from SSL-enabled devices is redirected to the QUIC proxy in NAT;
        // FORWARD must not reject it
        Assertions.assertEquals(Action.returnFromChain(), filterForward.udpPacket(sslEnabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.udpPacket(enabledDevice, externalHost, 443));

        // HTTPS via TCP is not blocked:
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(sslEnabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(enabledDevice, externalHost, 443));
    }

    @Test
    public void testHttp3Redirect() {
        natPre.setInput(standardInterface);
        filterForward.setInput(standardInterface);

        // SSL-enabled devices get UDP/443 DNATed to the local QUIC proxy port
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, quicProxyPort), natPre.udpPacket(sslEnabledDevice, externalHost, 443));

        // Devices without SSL inspection remain unchanged (no NAT redirect, FORWARD allows UDP/443)
        Assertions.assertEquals(Action.returnFromChain(), natPre.udpPacket(enabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.udpPacket(sslEnabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.udpPacket(enabledDevice, externalHost, 443));

        // Disabled devices stay isolated even if they are listed as SSL-enabled
        Mockito.when(deviceIpFilter.getSslEnabledDevicesIps()).thenReturn(List.of(sslEnabledDevice, disabledDevice));
        createTablesAndSimulators(generator);
        natPre.setInput(standardInterface);
        Assertions.assertEquals(Action.returnFromChain(), natPre.udpPacket(disabledDevice, externalHost, 443));
    }

    @Test
    public void testDotAndDoqBlockedForClientsOnPort853() {
        filterForward.setInput(standardInterface);
        filterInput.setInput(standardInterface);
        filterOutput.setOutput(standardInterface);

        for (String client : List.of(enabledDevice, sslEnabledDevice, disabledDevice)) {
            Assertions.assertEquals(Action.rejectWithTcpReset(), filterForward.tcpPacket(client, externalHost, 853));
            Assertions.assertEquals(Action.reject(), filterForward.udpPacket(client, externalHost, 853));
            Assertions.assertEquals(Action.rejectWithTcpReset(), filterInput.tcpPacket(client, eBlockerIp, 853));
            Assertions.assertEquals(Action.reject(), filterInput.udpPacket(client, eBlockerIp, 853));
        }

        // eBlocker's own outgoing DoT/DoQ traffic (e.g. Secure DNS upstream) uses OUTPUT and remains allowed
        Assertions.assertEquals(Action.returnFromChain(), filterOutput.tcpPacket(eBlockerIp, externalHost, 853));
        Assertions.assertEquals(Action.returnFromChain(), filterOutput.udpPacket(eBlockerIp, externalHost, 853));
        Assertions.assertTrue(filterTable.chain("OUTPUT").getRules().stream()
                .noneMatch(rule -> Integer.valueOf(853).equals(rule.getDestinationPort())));

        // Other client traffic is not affected by the port 853 blocking rules
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(enabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.udpPacket(enabledDevice, externalHost, 443));
    }

    @Test
    public void testFilterBlockIpv6() {
        // Block IPv6 to VPN without IPv6 support:
        Assertions.assertEquals(Action.rejectWithTcpReset(), filterForward.tcpPacket(anonVpnOnlyIp4Device, externalHost, 1234));
        Assertions.assertEquals(Action.rejectWithTcpReset(), filterInput.tcpPacket(anonVpnOnlyIp4Device, externalHost, 443));

        // Do *not* block IPv6 to Tor (version in Bookworm now supports IPv6):
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(torClientDevice, externalHost, 1234));
        Assertions.assertEquals(Action.returnFromChain(), filterInput.tcpPacket(torClientDevice, externalHost, 443));

        // Pass IPv6 to VPN with IPv6 support
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(anonVpnWithIp6Device, externalHost, 1234));
        Assertions.assertEquals(Action.returnFromChain(), filterInput.tcpPacket(anonVpnWithIp6Device, externalHost, 443));

        // Traffic from link-local addresses always passes:
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(anonVpnWithIp6DeviceLocal, externalHost, 1234));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(anonVpnOnlyIp4DeviceLocal, externalHost, 1234));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(torClientDeviceLocal, externalHost, 1234));
    }

    @Test
    public void testTorRouting() {
        natPre.setInput(standardInterface);
        natOutput.setOutput(standardInterface);
        filterForward.setInput(standardInterface);

        // HTTP(S) traffic is routed to Squid
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, proxyPort), natPre.tcpPacket(torClientDevice, externalHost, 80));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, proxyHTTPSPort), natPre.tcpPacket(torClientDevice, externalHost, 443));

        // Squid marks traffic from Tor enabled devices with 0x100:
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, torPort), natOutput.tcpPacket(eBlockerIp, externalHost, 443, Rule.State.NEW, 256));

        // Unmarked packets are *not* redirected to Tor:
        Assertions.assertEquals(Action.returnFromChain(), natOutput.tcpPacket(eBlockerIp, externalHost, 443));

        // Other TCP traffic is directly routed to Tor:
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, torPort), natPre.tcpPacket(torClientDevice, externalHost, 1234));

        // UDP is not supported by Tor, so not processed in NAT table
        Assertions.assertEquals(Action.returnFromChain(), natPre.udpPacket(torClientDevice, externalHost, 1234));

        // ... but it is not forwarded to the router
        Assertions.assertEquals(Action.reject(), filterForward.udpPacket(torClientDevice, externalHost, 1234));

        // HTTP/3 from Tor clients must not be redirected to the QUIC proxy; Tor's FORWARD reject remains
        Assertions.assertEquals(Action.returnFromChain(), natPre.udpPacket(torClientDevice, externalHost, 443));
        Assertions.assertEquals(Action.reject(), filterForward.udpPacket(torClientDevice, externalHost, 443));
    }

    @Test
    public void testMasquerading() {
        natPost.setOutput(standardInterface);

        // enabled device: masquerading
        Assertions.assertEquals(Action.masquerade(), natPost.tcpPacket(enabledDevice, externalHost, 1234));

        // disabled device: no masquerading
        Assertions.assertEquals(Action.returnFromChain(), natPost.tcpPacket(disabledDevice, externalHost, 1234));

        // untracked temporary privacy IPv6 address: no masquerading (and not masqueraded at all)
        Assertions.assertEquals(Action.returnFromChain(), natPost.tcpPacket("2a00:1111::dead:beef", externalHost, 1234));
    }

    @Test
    public void testDisabledAndUnknownDevicesNat() {
        generator.setDnsEnabled(true);
        createTablesAndSimulators(generator);
        natPre.setInput(standardInterface);

        // Enabled device DNS and HTTP are redirected
        Assertions.assertEquals(Action.redirectTo(localDnsPort), natPre.udpPacket(enabledDevice, externalHost, 53));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, proxyPort), natPre.tcpPacket(enabledDevice, externalHost, 80));

        // Disabled device external DNS and HTTP pass through, while explicit DNS to eBlocker works
        Assertions.assertEquals(Action.returnFromChain(), natPre.udpPacket(disabledDevice, externalHost, 53));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), natPre.udpPacket(disabledDevice, eBlockerIp, 53));
        Assertions.assertEquals(Action.returnFromChain(), natPre.tcpPacket(disabledDevice, externalHost, 80));

        // Untracked temporary privacy IPv6 address is not redirected to eblocker-dns or Squid on port 80
        Assertions.assertEquals(Action.returnFromChain(), natPre.udpPacket("2a00:1111::dead:beef", externalHost, 53));
        Assertions.assertEquals(Action.returnFromChain(), natPre.tcpPacket("2a00:1111::dead:beef", externalHost, 80));
    }

    @Test
    public void testDisabledMacBypassPrecedesProxyRedirect() {
        List<Rule> rules = natTable.chain("local-redirects").getRules();
        int macRuleIndex = -1;
        int proxyRedirectIndex = -1;
        for (int i = 0; i < rules.size(); i++) {
            String rule = rules.get(i).toString();
            if ("-i eth0 -m mac --mac-source 02:25:60:00:00:10 -j RETURN".equals(rule)) {
                macRuleIndex = i;
            }
            if (rule.contains("--dport 80") && rule.contains("-j DNAT")) {
                proxyRedirectIndex = i;
            }
        }
        Assertions.assertTrue(macRuleIndex >= 0, "disabled-device MAC bypass rule must exist");
        Assertions.assertTrue(proxyRedirectIndex > macRuleIndex, "disabled-device MAC bypass must precede proxy redirect");
    }

    @Test
    public void testMissingLinkLocalAddress() {
        generator.setOwnIpAddress(null);
        createTablesAndSimulators(generator);
        Assertions.assertEquals(Action.returnFromChain(), natPre.tcpPacket(enabledDevice, externalHost, 80));
    }

    private OpenVpnClientState createAnonVpnClient(String anonVpnInterface, int anonVpnRoute, String anonVpnDeviceId, String gateway) {
        OpenVpnClientState client = new OpenVpnClientState();
        client.setState(OpenVpnClientState.State.ACTIVE);
        client.setDevices(Set.of(anonVpnDeviceId));
        client.setVirtualInterfaceName(anonVpnInterface);
        client.setRoute(anonVpnRoute);
        client.setGatewayIp6(gateway);
        return client;
    }

    @Test
    public void testRules() {
        // There are some sanity checks in Rule#toString()
        getAllRules().forEach(rule -> Assertions.assertNotNull(rule.toString()));
    }
}
