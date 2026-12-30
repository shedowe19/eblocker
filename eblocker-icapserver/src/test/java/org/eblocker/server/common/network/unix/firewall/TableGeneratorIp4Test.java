/*
 * Copyright 2021 eBlocker Open Source UG (haftungsbeschraenkt)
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

public class TableGeneratorIp4Test extends TableGeneratorTestBase {
    private final String anonVpnInterface = "tun0";

    private final String eBlockerIp = "192.168.1.2";
    private final String fallbackIp = "169.254.94.109";
    private final String parentalControlRedirectIp = "169.254.93.109";

    private final String disabledDevice = "192.168.1.41";
    private final String enabledDevice = "192.168.1.42";
    private final String sslEnabledDevice = "192.168.1.43";
    private final String mobileVpnDevice = "10.8.0.23";
    private final String mobileVpnLocalAccessDevice = "10.8.0.24";
    private final String anonVpnClientDevice = "192.168.1.44";
    private final String torClientDevice = "192.168.1.45";
    private final String otherLocalDevice = "192.168.1.23";
    private final String externalHost = "4.3.2.1";

    // eBlocker Mobile settings
    private final String mobileVpnIp = "10.8.0.1";
    private final String mobileVpnSubnet = "10.8.0.0";
    private final String mobileVpnNetmask = "255.255.255.0";

    // Setting for anonymization via OpenVPN
    private static final String anonVpnClientDeviceId = "anonVpnClientDeviceId";
    private final String anonVpnEndpointIp = "100.42.23.7";
    private final int anonVpnClientRoute = 1;

    private TableGeneratorIp4 generator;

    @BeforeEach
    public void setUp() {
        generator = new TableGeneratorIp4(standardInterface,
                mobileVpnInterface, mobileVpnSubnet, mobileVpnNetmask,
                proxyPort, proxyHTTPSPort, quicProxyPort,
                13,
                httpPort, httpsPort,
                parentalControlRedirectIp, parentalControlRedirectHttpPort, parentalControlRedirectHttpsPort,
                fallbackIp,
                "malware",
                1194, localDnsPort, torPort,9053, 256);

        deviceIpFilter = Mockito.mock(IpAddressFilter.class);
        Mockito.when(deviceIpFilter.getEnabledDevicesIps()).thenReturn(List.of(enabledDevice, sslEnabledDevice, mobileVpnDevice, mobileVpnLocalAccessDevice, torClientDevice, anonVpnClientDevice));
        Mockito.when(deviceIpFilter.getDisabledDevicesIps()).thenReturn(List.of(disabledDevice));
        Mockito.when(deviceIpFilter.getSslEnabledDevicesIps()).thenReturn(List.of(sslEnabledDevice, mobileVpnDevice, torClientDevice, anonVpnClientDevice));
        Mockito.when(deviceIpFilter.getDevicesIps(Set.of(anonVpnClientDeviceId))).thenReturn(List.of(anonVpnClientDevice));
        Mockito.when(deviceIpFilter.getTorDevicesIps()).thenReturn(List.of(torClientDevice));
        Mockito.when(deviceIpFilter.getMobileVpnDevicesIps()).thenReturn(List.of(mobileVpnDevice, mobileVpnLocalAccessDevice));
        Mockito.when(deviceIpFilter.getMobileVpnDevicesPrivateNetworkAccessIps()).thenReturn(List.of(mobileVpnLocalAccessDevice));

        OpenVpnClientState vpnClient = new OpenVpnClientState();
        vpnClient.setLocalEndpointIp(anonVpnEndpointIp);
        vpnClient.setDevices(Set.of(anonVpnClientDeviceId));
        vpnClient.setState(OpenVpnClientState.State.ACTIVE);
        vpnClient.setVirtualInterfaceName(anonVpnInterface);
        vpnClient.setRoute(anonVpnClientRoute);
        anonVpnClients = Set.of(vpnClient);

        generator.setOwnIpAddress(eBlockerIp);
        generator.setNetworkMask("255.255.255.0");
        generator.setMobileVpnIpAddress(mobileVpnIp);
        generator.setDnsEnabled(true);
        generator.setSslEnabled(true);
        generator.setMasqueradeEnabled(true);
        generator.setMobileVpnServerEnabled(true);

        createTablesAndSimulators(generator);
    }

    @Test
    public void testNatPreRouting() {
        Simulator sim = natPre;
        sim.setInput(standardInterface);

        // HTTP is redirected to Squid
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, proxyPort), sim.tcpPacket(enabledDevice, externalHost, 80));

        // ... but not for disabled devices
        Assertions.assertEquals(Action.returnFromChain(), sim.tcpPacket(disabledDevice, externalHost, 80));

        // HTTPS is redirected to Squid
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, proxyHTTPSPort), sim.tcpPacket(sslEnabledDevice, externalHost, 443));

        // ... but not if SSL is disabled for the device (or the device is disabled)
        Assertions.assertEquals(Action.returnFromChain(), sim.tcpPacket(enabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), sim.tcpPacket(disabledDevice, externalHost, 443));

        // HTTP/3 (UDP/443) from SSL-enabled devices is redirected to the local QUIC proxy
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, quicProxyPort), sim.udpPacket(sslEnabledDevice, externalHost, 443));

        // ... but UDP/443 from devices without SSL inspection (or disabled devices) passes through
        Assertions.assertEquals(Action.returnFromChain(), sim.udpPacket(enabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), sim.udpPacket(disabledDevice, externalHost, 443));

        // Local network traffic is not redirected to the QUIC proxy
        Assertions.assertEquals(Action.returnFromChain(), sim.udpPacket(sslEnabledDevice, otherLocalDevice, 443));

        // UDP:80 passes through
        Assertions.assertEquals(Action.returnFromChain(), sim.udpPacket(enabledDevice, externalHost, 80));

        // DNS sent explicitly to eBlocker is redirected to eblocker-dns (UDP and TCP)
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), sim.udpPacket(enabledDevice, eBlockerIp, 53));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), sim.tcpPacket(enabledDevice, eBlockerIp, 53));

        // DNS from enabled devices to external servers is redirected to eblocker-dns (UDP and TCP)
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), sim.udpPacket(enabledDevice, externalHost, 53));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), sim.tcpPacket(enabledDevice, externalHost, 53));

        // DNS over TCP to local devices (e.g. router) is intercepted before the private-network TCP RETURN rule
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), sim.tcpPacket(enabledDevice, otherLocalDevice, 53));

        // DNS from disabled devices also passes through
        Assertions.assertEquals(Action.returnFromChain(), sim.udpPacket(disabledDevice, externalHost, 53));
        Assertions.assertEquals(Action.returnFromChain(), sim.tcpPacket(disabledDevice, externalHost, 53));

        // Local network traffic to other devices passes through
        Assertions.assertEquals(Action.returnFromChain(), sim.tcpPacket(enabledDevice, otherLocalDevice, 80));
        Assertions.assertEquals(Action.returnFromChain(), sim.udpPacket(enabledDevice, otherLocalDevice, 1234));
    }

    @Test
    public void testNatPostRouting() {
        Simulator sim = natPost;
        sim.setOutput(standardInterface);

        // Outgoing traffic is masqueraded
        Assertions.assertEquals(Action.masquerade(), sim.tcpPacket(enabledDevice, externalHost, 80));
        Assertions.assertEquals(Action.masquerade(), sim.tcpPacket(enabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.masquerade(), sim.tcpPacket(enabledDevice, externalHost, 22));
    }

    @Test
    public void testFilterForward() {
        // HTTP/3 from SSL-enabled devices is redirected to the QUIC proxy in NAT;
        // FORWARD must not reject it (failed QUIC proxy connections are handled by the proxy itself)
        Assertions.assertEquals(Action.returnFromChain(), filterForward.udpPacket(sslEnabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.udpPacket(enabledDevice, externalHost, 443));

        // HTTPS via TCP is not blocked:
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(sslEnabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(enabledDevice, externalHost, 443));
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

        filterForward.setInput(mobileVpnInterface);
        filterInput.setInput(mobileVpnInterface);
        Assertions.assertEquals(Action.rejectWithTcpReset(), filterForward.tcpPacket(mobileVpnDevice, externalHost, 853));
        Assertions.assertEquals(Action.reject(), filterForward.udpPacket(mobileVpnDevice, externalHost, 853));
        Assertions.assertEquals(Action.rejectWithTcpReset(), filterInput.tcpPacket(mobileVpnDevice, mobileVpnIp, 853));
        Assertions.assertEquals(Action.reject(), filterInput.udpPacket(mobileVpnDevice, mobileVpnIp, 853));

        // eBlocker's own outgoing DoT/DoQ traffic (e.g. Secure DNS upstream) uses OUTPUT and remains allowed
        Assertions.assertEquals(Action.returnFromChain(), filterOutput.tcpPacket(eBlockerIp, externalHost, 853));
        Assertions.assertEquals(Action.returnFromChain(), filterOutput.udpPacket(eBlockerIp, externalHost, 853));
        Assertions.assertTrue(filterTable.chain("OUTPUT").getRules().stream()
                .noneMatch(rule -> Integer.valueOf(853).equals(rule.getDestinationPort())));

        // Other client traffic is not affected by the port 853 blocking rules
        filterForward.setInput(standardInterface);
        Assertions.assertEquals(Action.returnFromChain(), filterForward.tcpPacket(enabledDevice, externalHost, 443));
        Assertions.assertEquals(Action.returnFromChain(), filterForward.udpPacket(enabledDevice, externalHost, 443));
    }

    @Test
    public void testParentalControlRedirect() {
        // Accessing the blocking IP on ports 80 and 443 redirects to 3003 and 3004:
        Assertions.assertEquals(Action.redirectTo(parentalControlRedirectIp, parentalControlRedirectHttpPort), natPre.tcpPacket(enabledDevice, parentalControlRedirectIp, 80));
        Assertions.assertEquals(Action.redirectTo(parentalControlRedirectIp, parentalControlRedirectHttpsPort), natPre.tcpPacket(enabledDevice, parentalControlRedirectIp, 443));

        // Filter allows access to 3003 and 3004:
        Assertions.assertEquals(Action.accept(), filterInput.tcpPacket(enabledDevice, parentalControlRedirectIp, parentalControlRedirectHttpPort));
        Assertions.assertEquals(Action.accept(), filterInput.tcpPacket(enabledDevice, parentalControlRedirectIp, parentalControlRedirectHttpsPort));

        // Everything else is filtered:
        Assertions.assertEquals(Action.drop(), filterInput.tcpPacket(enabledDevice, parentalControlRedirectIp, 1234));
        Assertions.assertEquals(Action.drop(), filterInput.udpPacket(enabledDevice, parentalControlRedirectIp, 1234));
    }

    @Test
    public void testParentalControlHttp3Priority() {
        String restrictedSslDevice = "192.168.1.46";
        Mockito.when(deviceIpFilter.getAccessRestrictedIps()).thenReturn(List.of(restrictedSslDevice));
        Mockito.when(deviceIpFilter.getSslEnabledDevicesIps()).thenReturn(List.of(restrictedSslDevice));
        createTablesAndSimulators(generator);
        natPre.setInput(standardInterface);
        filterForward.setInput(standardInterface);

        // Parental Control TCP redirects still take precedence:
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, parentalControlRedirectHttpPort), natPre.tcpPacket(restrictedSslDevice, externalHost, 80));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, parentalControlRedirectHttpsPort), natPre.tcpPacket(restrictedSslDevice, externalHost, 443));

        // Access-restricted devices must not reach the local QUIC proxy; FORWARD still drops their UDP/443
        Assertions.assertEquals(Action.returnFromChain(), natPre.udpPacket(restrictedSslDevice, externalHost, 443));
        Assertions.assertEquals(Action.drop(), filterForward.udpPacket(restrictedSslDevice, externalHost, 443));
    }

    @Test
    public void testAccessSettings() {
        natPre.setInput(standardInterface);

        // Access settings from local network
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, httpPort), natPre.tcpPacket(enabledDevice, eBlockerIp, 80));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, httpsPort), natPre.tcpPacket(enabledDevice, eBlockerIp, 443));

        // Access settings at emergency IP
        Assertions.assertEquals(Action.redirectTo(fallbackIp, httpPort), natPre.tcpPacket(enabledDevice, fallbackIp, 80));
        Assertions.assertEquals(Action.redirectTo(fallbackIp, httpsPort), natPre.tcpPacket(enabledDevice, fallbackIp, 443));

        // Access settings remotely
        natPre.setInput(mobileVpnInterface);
        Assertions.assertEquals(Action.redirectTo(mobileVpnIp, httpPort), natPre.tcpPacket(mobileVpnDevice, mobileVpnIp, 80));
        Assertions.assertEquals(Action.redirectTo(mobileVpnIp, httpsPort), natPre.tcpPacket(mobileVpnDevice, mobileVpnIp, 443));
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

        // With DNS firewall enabled, DNS over TCP is handled by eblocker-dns before the generic Tor TCP redirect:
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), natPre.tcpPacket(torClientDevice, externalHost, 53));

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
    public void testMobileVpn() {
        natPre.setInput(mobileVpnInterface);
        natPost.setOutput(standardInterface);
        filterForward.setInput(mobileVpnInterface);

        // Outgoing traffic from mobile clients is masqueraded
        Assertions.assertEquals(Action.masquerade(), natPost.tcpPacket(mobileVpnDevice, externalHost, 1234));

        // mobile device with local access:
        Assertions.assertEquals(Action.accept(), filterForward.tcpPacket(mobileVpnLocalAccessDevice, otherLocalDevice, 1234));
        Assertions.assertEquals(Action.accept(), filterForward.udpPacket(mobileVpnLocalAccessDevice, otherLocalDevice, 1234));

        // mobile device without local access:
        Assertions.assertEquals(Action.reject(), filterForward.tcpPacket(mobileVpnDevice, otherLocalDevice, 1234));
        Assertions.assertEquals(Action.reject(), filterForward.udpPacket(mobileVpnDevice, otherLocalDevice, 1234));

        // ports 80 and 443 are redirected to Squid:
        Assertions.assertEquals(Action.redirectTo(mobileVpnIp, proxyPort), natPre.tcpPacket(mobileVpnDevice, externalHost, 80));
        Assertions.assertEquals(Action.redirectTo(mobileVpnIp, proxyHTTPSPort), natPre.tcpPacket(mobileVpnDevice, externalHost, 443));

        // HTTP/3 is redirected to the QUIC proxy on the mobile VPN target IP:
        Assertions.assertEquals(Action.redirectTo(mobileVpnIp, quicProxyPort), natPre.udpPacket(mobileVpnDevice, externalHost, 443));

        // DNS to external servers is redirected over UDP and TCP to the local DNS firewall on the mobile VPN target IP:
        Assertions.assertEquals(Action.redirectTo(mobileVpnIp, localDnsPort), natPre.udpPacket(mobileVpnDevice, externalHost, 53));
        Assertions.assertEquals(Action.redirectTo(mobileVpnIp, localDnsPort), natPre.tcpPacket(mobileVpnDevice, externalHost, 53));
        Assertions.assertEquals(Action.redirectTo(mobileVpnIp, localDnsPort), natPre.tcpPacket(mobileVpnDevice, mobileVpnIp, 53));
    }

    @Test
    public void testDnsTcpRedirectWithDnsDisabledAndLoopbackOutput() {
        generator.setDnsEnabled(false);
        createTablesAndSimulators(generator);
        natPre.setInput(standardInterface);
        natOutput.setOutput("lo");

        // Direct DNS queries to the eBlocker are answered over TCP even if the DNS firewall is disabled:
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), natPre.tcpPacket(enabledDevice, eBlockerIp, 53));

        // External DNS over TCP is not intercepted if the DNS firewall is disabled:
        Assertions.assertEquals(Action.returnFromChain(), natPre.tcpPacket(enabledDevice, externalHost, 53));

        // Local DNS queries over TCP to 127.0.0.1:53 are redirected to CoreDNS on 5300:
        Assertions.assertEquals(Action.redirectTo("127.0.0.1", localDnsPort), natOutput.tcpPacket("127.0.0.1", "127.0.0.1", 53));
    }

    @Test
    public void testAnonVpn() {
        natPre.setInput(standardInterface);

        // ports 80 and 443 are redirected to Squid:
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, proxyPort), natPre.tcpPacket(anonVpnClientDevice, externalHost, 80));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, proxyHTTPSPort), natPre.tcpPacket(anonVpnClientDevice, externalHost, 443));

        // HTTP/3 is redirected to the QUIC proxy:
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, quicProxyPort), natPre.udpPacket(anonVpnClientDevice, externalHost, 443));

        // Outgoing traffic from VPN clients is masqueraded
        natPost.setOutput(anonVpnInterface);
        Assertions.assertEquals(Action.masquerade(), natPost.tcpPacket(anonVpnClientDevice, externalHost, 80));

        // packets are marked for VPN routing
        Assertions.assertEquals(Action.setMark(anonVpnClientRoute), mangleVpn.tcpPacket(anonVpnClientDevice, externalHost, 1234));
        Assertions.assertEquals(Action.setMark(anonVpnClientRoute), mangleVpn.udpPacket(anonVpnClientDevice, externalHost, 1234));

        // packets from other devices are not marked:
        Assertions.assertEquals(Action.returnFromChain(), mangleVpn.tcpPacket(enabledDevice, externalHost, 1234));

        // eblocker-dns binds to the VPN tunnel's endpoint IP for outgoing DNS packets.
        // If the destination IP (i.e. the DNS server) is not within the tunnel interface's IP range, the packets must also be marked.
        // Otherwise they do not go into the tunnel but take the default route.
        Assertions.assertEquals(Action.setMark(anonVpnClientRoute), mangleOutput.udpPacket(anonVpnEndpointIp, externalHost, 53));
    }

    @Test
    public void testAccessFromPublicAddresses() {
        filterInput.setInput(standardInterface);

        // Filter allows access from private IPs
        Assertions.assertEquals(Action.accept(), filterInput.tcpPacket(enabledDevice, eBlockerIp, 1234));
        Assertions.assertEquals(Action.accept(), filterInput.udpPacket(enabledDevice, eBlockerIp, 1234));

        // Filter denies access from public IPs opening new connections...
        Assertions.assertEquals(Action.drop(), filterInput.tcpPacket(externalHost, eBlockerIp, 1234, Rule.State.NEW));
        Assertions.assertEquals(Action.drop(), filterInput.udpPacket(externalHost, eBlockerIp, 1234, Rule.State.NEW));

        // ... except for eBlocker Mobile:
        Assertions.assertEquals(Action.accept(), filterInput.udpPacket(externalHost, eBlockerIp, 1194, Rule.State.NEW));

        // But eBlocker may establish connections to public addresses and get responses:
        Assertions.assertEquals(Action.accept(), filterInput.tcpPacket(externalHost, eBlockerIp, 1234, Rule.State.ESTABLISHED));
        Assertions.assertEquals(Action.accept(), filterInput.udpPacket(externalHost, eBlockerIp, 1234, Rule.State.ESTABLISHED));
    }

    @Test
    public void testDisabledDeviceMacBypassDoesNotAffectEnabledDevices() {
        Mockito.when(deviceIpFilter.getDisabledDevicesMacs()).thenReturn(List.of("66:77:88:99:aa:bb"));
        createTablesAndSimulators(generator);
        natPre.setInput(standardInterface);

        // MAC-based RETURN rule isolates packets matching the disabled MAC even from an unknown IP
        Assertions.assertEquals(Action.returnFromChain(), natPre.udpPacket("192.168.1.240", externalHost, 53, "66:77:88:99:aa:bb"));
        Assertions.assertEquals(Action.returnFromChain(), natPre.tcpPacket("192.168.1.240", externalHost, 80, "66:77:88:99:aa:bb"));

        // Enabled device packets (with enabled MAC or IP-only test calls) are still redirected normally
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), natPre.udpPacket(enabledDevice, externalHost, 53, "00:11:22:33:44:55"));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, localDnsPort), natPre.udpPacket(enabledDevice, externalHost, 53));
        Assertions.assertEquals(Action.redirectTo(eBlockerIp, proxyPort), natPre.tcpPacket(enabledDevice, externalHost, 80));
    }

    @Test
    public void testRules() {
        // There are some sanity checks in Rule#toString()
        getAllRules().forEach(rule -> Assertions.assertNotNull(rule.toString()));
    }
}
