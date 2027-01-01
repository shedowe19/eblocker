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

class TableGeneratorIp6WireGuardTest extends TableGeneratorTestBase {

    private static final String WG_INTERFACE = "wg0";
    private static final int WG_PORT = 51820;
    private static final String ULA_PREFIX = "fd12:3456:789a:1::/64";
    private static final String WG_SERVER = "fd12:3456:789a:1::1";
    private static final String WG_PEER = "fd12:3456:789a:1::2";
    private static final String WG_PEER_LAN = "fd12:3456:789a:1::3";
    private static final String WG_PEER_IPV6 = WG_PEER + "/128";
    private static final String WG_PEER_LAN_IPV6 = WG_PEER_LAN + "/128";
    private static final String EXTERNAL_IPV6 = "2001:db8:abcd::1";
    private static final String LAN_ULA = "fd12:3456:789a:1::99";
    private static final String LINK_LOCAL = "fe80::99";

    private TableGeneratorIp6 generator;

    @BeforeEach
    void setUp() {
        generator = new TableGeneratorIp6(standardInterface, mobileVpnInterface,
                httpPort, httpsPort, proxyPort, proxyHTTPSPort, quicProxyPort, proxyHTTPSMacPort,
                localDnsPort, "malware6", torPort, torDnsPort, torMark);
        deviceIpFilter = Mockito.mock(IpAddressFilter.class);
        Mockito.when(deviceIpFilter.getEnabledDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getDisabledDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getDisabledDevicesMacs()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getEnabledDevicesMacs()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getSslEnabledDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getSslEnabledDevicesMacs()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getTorDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getTorDevicesMacs()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getMalwareDevicesIps()).thenReturn(Collections.emptyList());
        Mockito.when(deviceIpFilter.getMalwareDevicesMacs()).thenReturn(Collections.emptyList());
        anonVpnClients = Set.of();
        generator.setOwnIpAddress("fe80::eb10");
        generator.setDnsEnabled(true);
        generator.setSslEnabled(false);
        generator.setMasqueradeEnabled(false);
        generator.setPrefixes(Set.of("2a00:1111::/64"));
        generator.setWireGuardUlaPrefix(ULA_PREFIX);
        generator.setWireGuardPeers(List.of(
                peer("10.13.13.2/32", WG_PEER_IPV6, false),
                peer("10.13.13.3/32", WG_PEER_LAN_IPV6, true)));
        generator.setWireGuardServerEnabled(true);
    }

    @Test
    void dnsDnatToCoreDnsAndNat66OnUplinkEvenWithoutMasquerade() {
        createTablesAndSimulators(generator);

        natPre.setInput(WG_INTERFACE);
        assertEquals(Action.redirectTo(WG_SERVER, localDnsPort),
                natPre.udpPacket(WG_PEER, WG_SERVER, 53));
        assertEquals(Action.redirectTo(WG_SERVER, localDnsPort),
                natPre.tcpPacket(WG_PEER, WG_SERVER, 53));
        assertEquals(Action.redirectTo(WG_SERVER, localDnsPort),
                natPre.udpPacket(WG_PEER, "2001:4860:4860::8888", 53));
        assertEquals(Action.redirectTo(WG_SERVER, localDnsPort),
                natPre.tcpPacket(WG_PEER, "2001:4860:4860::8888", 53));
        // Tunnel peers get routed/NAT + DNS only: no proxy/Tor redirects.
        assertEquals(Action.returnFromChain(), natPre.tcpPacket(WG_PEER, EXTERNAL_IPV6, 80));
        assertEquals(Action.returnFromChain(), natPre.tcpPacket(WG_PEER, EXTERNAL_IPV6, 443));
        assertEquals(Action.returnFromChain(), natPre.udpPacket(WG_PEER, EXTERNAL_IPV6, 443));

        natPost.setOutput(standardInterface);
        assertEquals(Action.masquerade(), natPost.udpPacket(WG_PEER, EXTERNAL_IPV6, 1234));
        natPost.setOutput(WG_INTERFACE);
        assertEquals(Action.returnFromChain(), natPost.udpPacket(WG_PEER, EXTERNAL_IPV6, 1234));

        String renderedNat = renderedRules(natTable);
        assertTrue(renderedNat.contains("-o " + standardInterface + " -s " + ULA_PREFIX + " -j MASQUERADE"));
        assertTrue(renderedNat.contains("-i " + WG_INTERFACE + " -p udp -m udp --dport 53 -j DNAT --to-destination ["
                + WG_SERVER + "]:" + localDnsPort));
        assertFalse(renderedNat.contains("-i " + WG_INTERFACE + " -j local-redirects"));
    }

    @Test
    void dnsCatchAllOnlyWhenDnsEnabledButExplicitResolverAlwaysAnswered() {
        generator.setDnsEnabled(false);
        createTablesAndSimulators(generator);
        natPre.setInput(WG_INTERFACE);
        assertEquals(Action.redirectTo(WG_SERVER, localDnsPort),
                natPre.udpPacket(WG_PEER, WG_SERVER, 53));
        assertEquals(Action.returnFromChain(),
                natPre.udpPacket(WG_PEER, "2001:4860:4860::8888", 53));
    }

    @Test
    void inputAllowsOnlyUdp51820AndKeepsDotDoqRejected() {
        createTablesAndSimulators(generator);
        filterInput.setInput(standardInterface);
        assertEquals(Action.accept(), filterInput.udpPacket(EXTERNAL_IPV6, WG_SERVER, WG_PORT));
        assertEquals(Action.rejectWithTcpReset(), filterInput.tcpPacket(EXTERNAL_IPV6, WG_SERVER, WG_PORT));
        assertEquals(Action.rejectWithTcpReset(), filterInput.tcpPacket(EXTERNAL_IPV6, WG_SERVER, 853));
        assertEquals(Action.reject(), filterInput.udpPacket(EXTERNAL_IPV6, WG_SERVER, 853));
        filterInput.setInput(WG_INTERFACE);
        assertEquals(Action.reject(), filterInput.udpPacket(WG_PEER, WG_SERVER, 853));
    }

    @Test
    void forwardWhitelistsGlobalUnicastPerPeerAndLanOnlyWithAllowLanAccess() {
        createTablesAndSimulators(generator);
        filterForward.setInput(WG_INTERFACE);
        filterForward.setOutput(standardInterface);

        assertEquals(Action.accept(), filterForward.tcpPacket(WG_PEER, EXTERNAL_IPV6, 443));
        assertEquals(Action.accept(), filterForward.udpPacket(WG_PEER_LAN, EXTERNAL_IPV6, 443));
        assertEquals(Action.reject(), filterForward.tcpPacket(WG_PEER, LAN_ULA, 443));
        assertEquals(Action.reject(), filterForward.tcpPacket(WG_PEER, LINK_LOCAL, 443));
        assertEquals(Action.accept(), filterForward.tcpPacket(WG_PEER_LAN, LAN_ULA, 443));
        assertEquals(Action.accept(), filterForward.tcpPacket(WG_PEER_LAN, LINK_LOCAL, 443));
        assertEquals(Action.reject(), filterForward.udpPacket(WG_PEER_LAN, "ff02::1", 5353));
        assertEquals(Action.reject(), filterForward.udpPacket(WG_PEER_LAN, "::", 53));
        // Unknown/non-authorized wg0 source is rejected by the blanket reject.
        assertEquals(Action.reject(), filterForward.tcpPacket("fd12:3456:789a:1::250", EXTERNAL_IPV6, 443));
    }

    @Test
    void dotAndDoqRejectsPrecedeWireGuardForwardAllows() {
        createTablesAndSimulators(generator);
        filterForward.setInput(WG_INTERFACE);
        filterForward.setOutput(standardInterface);
        assertEquals(Action.rejectWithTcpReset(), filterForward.tcpPacket(WG_PEER, EXTERNAL_IPV6, 853));
        assertEquals(Action.reject(), filterForward.udpPacket(WG_PEER, EXTERNAL_IPV6, 853));
    }

    @Test
    void invalidOrMismatchedPeerAddressesAreExcludedAndRejected() {
        generator.setWireGuardPeers(List.of(
                peer("10.13.13.2/32", WG_PEER_IPV6, true),
                peer("10.13.13.3/32", "fd12:3456:789a:1::4/128", true),
                peer("10.13.13.4/32", "fd00::4/128", true),
                peer("10.13.13.5/32", null, true)));
        createTablesAndSimulators(generator);
        filterForward.setInput(WG_INTERFACE);
        filterForward.setOutput(standardInterface);
        assertEquals(Action.accept(), filterForward.tcpPacket(WG_PEER, EXTERNAL_IPV6, 443));
        assertEquals(Action.reject(), filterForward.tcpPacket(WG_PEER_LAN, EXTERNAL_IPV6, 443));
        assertEquals(Action.reject(), filterForward.tcpPacket("fd12:3456:789a:1::4", EXTERNAL_IPV6, 443));
        assertEquals(Action.reject(), filterForward.tcpPacket("fd00::4", EXTERNAL_IPV6, 443));
    }

    @Test
    void invalidUlaFailsClosedWithForwardRejectAndNoNat() {
        generator.setWireGuardUlaPrefix("fc00::/64");
        generator.setWireGuardPeers(List.of(peer("10.13.13.2/32", WG_PEER_IPV6, true)));
        createTablesAndSimulators(generator);
        filterForward.setInput(WG_INTERFACE);
        filterForward.setOutput(standardInterface);
        assertEquals(Action.reject(), filterForward.tcpPacket(WG_PEER, EXTERNAL_IPV6, 443));
        natPre.setInput(WG_INTERFACE);
        assertEquals(Action.returnFromChain(), natPre.udpPacket(WG_PEER, WG_SERVER, 53));
        assertFalse(renderedRules(natTable).contains("MASQUERADE"));
    }

    @Test
    void disabledOrDowngradedServerLeavesNoWireGuardRulesInAnyIpv6Table() {
        generator.setWireGuardServerEnabled(false);
        createTablesAndSimulators(generator);
        for (Table table : List.of(natTable, filterTable, mangleTable)) {
            String rendered = renderedRules(table);
            assertFalse(rendered.contains(WG_INTERFACE), rendered);
            assertFalse(rendered.contains(Integer.toString(WG_PORT)), rendered);
            assertFalse(rendered.contains(ULA_PREFIX), rendered);
            assertFalse(rendered.contains(WG_SERVER), rendered);
            assertFalse(rendered.contains("fd12:3456"), rendered);
        }
    }

    @Test
    void noPeersStillRejectsAllWireGuardForwarding() {
        generator.setWireGuardPeers(List.of());
        createTablesAndSimulators(generator);
        filterForward.setInput(WG_INTERFACE);
        filterForward.setOutput(standardInterface);
        assertEquals(Action.reject(), filterForward.tcpPacket(WG_PEER, EXTERNAL_IPV6, 443));
        filterForward.setInput(standardInterface);
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(EXTERNAL_IPV6, EXTERNAL_IPV6, 443));
    }

    private String renderedRules(Table table) {
        return table.getChains().stream()
                .flatMap(chain -> chain.getRulesAsStrings().stream())
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private WireGuardPeer peer(String allowedIp, String allowedIp6, boolean allowLan) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setAllowedIp(allowedIp);
        peer.setAllowedIp6(allowedIp6);
        peer.setAllowLanAccess(allowLan);
        return peer;
    }
}
