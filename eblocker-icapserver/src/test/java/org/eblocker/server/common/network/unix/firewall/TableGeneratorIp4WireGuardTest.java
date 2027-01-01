package org.eblocker.server.common.network.unix.firewall;

import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableGeneratorIp4WireGuardTest extends TableGeneratorTestBase {

    private static final String WG_INTERFACE = "wg0";
    private static final String WG_PEER = "10.13.13.2";
    private static final int WG_PORT = 51820;
    private static final String EBLOCKER_IP = "192.168.1.2";
    private static final String OTHER_LOCAL = "192.168.1.23";
    private static final String EXTERNAL = "4.3.2.1";

    private TableGeneratorIp4 generator;

    @BeforeEach
    void setUp() {
        generator = new TableGeneratorIp4(standardInterface, mobileVpnInterface,
                "10.8.0.0", "255.255.255.0",
                proxyPort, proxyHTTPSPort, quicProxyPort,
                13, httpPort, httpsPort,
                "169.254.93.109", parentalControlRedirectHttpPort, parentalControlRedirectHttpsPort,
                "169.254.94.109", "malware",
                1194, localDnsPort, torPort, torDnsPort, torMark);
        deviceIpFilter = Mockito.mock(IpAddressFilter.class);
        Mockito.when(deviceIpFilter.getEnabledDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getDisabledDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getDisabledDevicesMacs()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getEnabledDevicesMacs()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getSslEnabledDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getTorDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getAccessRestrictedIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getMobileVpnDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getMobileVpnDevicesPrivateNetworkAccessIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getMalwareDevicesIps()).thenReturn(Collections.emptyList());
        anonVpnClients = Set.of();
        generator.setOwnIpAddress(EBLOCKER_IP);
        generator.setNetworkMask("255.255.255.0");
        generator.setGatewayIpAddress("192.168.1.1");
        generator.setDnsEnabled(true);
        generator.setSslEnabled(false);
        generator.setMasqueradeEnabled(true);
        generator.setMobileVpnServerEnabled(false);
    }

    @Test
    void enabledServerNatsFullTunnelAndAllowsUdp51820Only() {
        generator.setMasqueradeEnabled(false);
        generator.setServerEnvironment(true);
        generator.setWireGuardServerEnabled(true);
        createTablesAndSimulators(generator);

        natPost.setOutput(standardInterface);
        assertEquals(Action.masquerade(), natPost.tcpPacket(WG_PEER, EXTERNAL, 1234));
        natPost.setOutput(WG_INTERFACE);
        assertEquals(Action.returnFromChain(), natPost.tcpPacket(WG_PEER, EXTERNAL, 1234));

        filterForward.setInput(WG_INTERFACE);
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(WG_PEER, EXTERNAL, 1234));
        assertEquals(Action.reject(), filterForward.tcpPacket(WG_PEER, OTHER_LOCAL, 1234));
        assertEquals(Action.reject(), filterForward.udpPacket(WG_PEER, OTHER_LOCAL, 1234));

        filterInput.setInput(standardInterface);
        assertEquals(Action.accept(), filterInput.udpPacket(EXTERNAL, EBLOCKER_IP, WG_PORT, Rule.State.NEW));
        assertEquals(Action.drop(), filterInput.tcpPacket(EXTERNAL, EBLOCKER_IP, WG_PORT, Rule.State.NEW));
    }

    @Test
    void disabledServerDropsUdp51820InServerModeAndNonServerMode() {
        generator.setServerEnvironment(true);
        generator.setWireGuardServerEnabled(false);
        createTablesAndSimulators(generator);
        filterInput.setInput(standardInterface);
        assertEquals(Action.drop(), filterInput.udpPacket(EXTERNAL, EBLOCKER_IP, WG_PORT, Rule.State.NEW));

        generator.setServerEnvironment(false);
        createTablesAndSimulators(generator);
        filterInput.setInput(standardInterface);
        assertEquals(Action.drop(), filterInput.udpPacket(EXTERNAL, EBLOCKER_IP, WG_PORT, Rule.State.NEW));
    }

    @Test
    void lanAccessIsGrantedPerValidatedPeerOnly() {
        generator.setWireGuardServerEnabled(true);
        generator.setWireGuardPeers(List.of(
                peer("10.13.13.2/32", false),
                peer("10.13.13.3/32", true),
                peer("10.13.13.1/32", true),
                peer("10.13.13.255/32", true),
                peer("10.13.13.04/32", true),
                peer("10.13.13.4/24", true),
                peer(" 10.13.13.5/32 ", true),
                peer("10.13.13.254/32", true)));
        createTablesAndSimulators(generator);
        filterForward.setInput(WG_INTERFACE);

        assertEquals(Action.reject(), filterForward.tcpPacket("10.13.13.2", OTHER_LOCAL, 1234));
        assertEquals(Action.accept(), filterForward.tcpPacket("10.13.13.3", OTHER_LOCAL, 1234));
        assertEquals(Action.accept(), filterForward.udpPacket("10.13.13.3", OTHER_LOCAL, 1234));
        assertEquals(Action.reject(), filterForward.tcpPacket("10.13.13.1", OTHER_LOCAL, 1234));
        assertEquals(Action.reject(), filterForward.tcpPacket("10.13.13.4", OTHER_LOCAL, 1234));
        assertEquals(Action.reject(), filterForward.tcpPacket("10.13.13.5", OTHER_LOCAL, 1234));
        assertEquals(Action.accept(), filterForward.tcpPacket("10.13.13.254", OTHER_LOCAL, 1234));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket("10.13.13.2", EXTERNAL, 1234));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket("10.13.13.3", EXTERNAL, 1234));
    }

    @Test
    void dotAndDoqRejectsPrecedeWireGuardAllowRules() {
        generator.setWireGuardServerEnabled(true);
        createTablesAndSimulators(generator);
        filterInput.setInput(standardInterface);
        assertEquals(Action.rejectWithTcpReset(),
                filterInput.tcpPacket(EXTERNAL, EBLOCKER_IP, 853, Rule.State.NEW));
        assertEquals(Action.reject(), filterInput.udpPacket(EXTERNAL, EBLOCKER_IP, 853, Rule.State.NEW));
        assertEquals(Action.accept(), filterInput.udpPacket(EXTERNAL, EBLOCKER_IP, WG_PORT, Rule.State.NEW));
    }

    @Test
    void routingModesDoNotChangeServerFirewallRules() {
        WireGuardPeer lanOnly = peer("10.13.13.2/32", false);
        lanOnly.setTunnelMode(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.LAN_ONLY);
        WireGuardPeer custom = peer("10.13.13.3/32", false);
        custom.setTunnelMode(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM);
        custom.setCustomAllowedIps(List.of("192.168.0.0/16"));
        WireGuardPeer fullTunnelWithLanAccess = peer("10.13.13.4/32", true);
        fullTunnelWithLanAccess.setTunnelMode(
                org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL);
        generator.setWireGuardServerEnabled(true);
        generator.setWireGuardPeers(List.of(lanOnly, custom, fullTunnelWithLanAccess));
        createTablesAndSimulators(generator);
        filterForward.setInput(WG_INTERFACE);

        // Routing modes only affect client config; server LAN access stays
        // governed exclusively by allowLanAccess.
        assertEquals(Action.reject(), filterForward.tcpPacket("10.13.13.2", OTHER_LOCAL, 1234));
        assertEquals(Action.reject(), filterForward.tcpPacket("10.13.13.3", OTHER_LOCAL, 1234));
        assertEquals(Action.accept(), filterForward.tcpPacket("10.13.13.4", OTHER_LOCAL, 1234));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket("10.13.13.2", EXTERNAL, 1234));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket("10.13.13.3", EXTERNAL, 1234));
        natPost.setOutput(standardInterface);
        assertEquals(Action.masquerade(), natPost.tcpPacket("10.13.13.2", EXTERNAL, 1234));
        assertEquals(Action.masquerade(), natPost.tcpPacket("10.13.13.3", EXTERNAL, 1234));
    }

    @Test
    void wireGuardRulesNeverAppearInIpv6Generator() {
        TableGeneratorIp6 ip6Generator = new TableGeneratorIp6(standardInterface, mobileVpnInterface,
                httpPort, httpsPort, proxyPort, proxyHTTPSPort, quicProxyPort, 3132,
                localDnsPort, "malware6", torPort, torDnsPort, torMark);
        ip6Generator.setOwnIpAddress("fe80::1");
        ip6Generator.setDnsEnabled(true);
        deviceIpFilter = Mockito.mock(IpAddressFilter.class);
        anonVpnClients = Set.of();
        Table nat = ip6Generator.generateNatTable(deviceIpFilter, anonVpnClients);
        Table filter = ip6Generator.generateFilterTable(deviceIpFilter, anonVpnClients);
        Table mangle = ip6Generator.generateMangleTable(deviceIpFilter, anonVpnClients);
        for (Table table : List.of(nat, filter, mangle)) {
            String rendered = table.toString();
            assertFalse(rendered.contains(WG_INTERFACE));
            assertFalse(rendered.contains(Integer.toString(WG_PORT)));
            assertFalse(rendered.contains("10.13.13"));
            assertFalse(rendered.contains("::1/64"));
        }
        assertTrue(nat != null && filter != null && mangle != null);
    }

    @Test
    void enabledServerRedirectsWireGuardDnsToCoreDnsWithDnsFirewall() {
        generator.setWireGuardServerEnabled(true);
        createTablesAndSimulators(generator);
        natPre.setInput(WG_INTERFACE);
        assertEquals(Action.redirectTo("10.13.13.1", localDnsPort),
                natPre.udpPacket(WG_PEER, "10.13.13.1", 53));
        assertEquals(Action.redirectTo("10.13.13.1", localDnsPort),
                natPre.tcpPacket(WG_PEER, "10.13.13.1", 53));
        assertEquals(Action.redirectTo("10.13.13.1", localDnsPort),
                natPre.udpPacket(WG_PEER, EXTERNAL, 53));
        assertEquals(Action.redirectTo("10.13.13.1", localDnsPort),
                natPre.tcpPacket(WG_PEER, EXTERNAL, 53));
        // No proxy/Tor redirects for wg0 peers.
        assertEquals(Action.returnFromChain(), natPre.tcpPacket(WG_PEER, EXTERNAL, 80));
        assertEquals(Action.returnFromChain(), natPre.tcpPacket(WG_PEER, EXTERNAL, 443));
        assertEquals(Action.returnFromChain(), natPre.tcpPacket(WG_PEER, EXTERNAL, torPort));

        String rules = renderedRules(natTable);
        assertTrue(rules.contains("-i wg0 -p udp -m udp --dport 53 -j DNAT --to-destination 10.13.13.1:" + localDnsPort));
    }

    @Test
    void dnsFirewallDisabledKeepsOnlyExplicitWireGuardResolverRedirect() {
        generator.setWireGuardServerEnabled(true);
        generator.setDnsEnabled(false);
        createTablesAndSimulators(generator);
        natPre.setInput(WG_INTERFACE);
        assertEquals(Action.redirectTo("10.13.13.1", localDnsPort),
                natPre.udpPacket(WG_PEER, "10.13.13.1", 53));
        assertEquals(Action.returnFromChain(), natPre.udpPacket(WG_PEER, EXTERNAL, 53));
    }

    @Test
    void disabledServerHasNoWireGuardDnsRules() {
        generator.setWireGuardServerEnabled(false);
        createTablesAndSimulators(generator);
        natPre.setInput(WG_INTERFACE);
        assertEquals(Action.returnFromChain(), natPre.udpPacket(WG_PEER, "10.13.13.1", 53));
        assertFalse(renderedRules(natTable).contains("-i wg0"));
    }

    private String renderedRules(Table table) {
        return table.getChains().stream()
                .flatMap(chain -> chain.getRulesAsStrings().stream())
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private WireGuardPeer peer(String allowedIp, boolean allowLan) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setAllowedIp(allowedIp);
        peer.setAllowLanAccess(allowLan);
        return peer;
    }
}
