package org.eblocker.server.common.network.unix.firewall;

import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anySet;

class TableGeneratorIp6WireGuardProviderTest extends TableGeneratorTestBase {

    private static final String PROVIDER_IF = "wg1";
    private static final String DEVICE_IPV6 = "2001:db8:1::50";
    private static final String DEVICE_IPV6_ULA = "fd12:3456:789a:1::50";
    private static final String EXTERNAL_IPV6 = "2001:4860:4860::8888";
    private static final String TUNNEL_IPV6 = "fd00::2";
    private static final String LAN_PREFIX = "2a00:1111::/64";
    private static final int ROUTE = 7;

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
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(Collections.emptyList());
        anonVpnClients = Set.of();
        generator.setOwnIpAddress("fe80::eb10");
        generator.setDnsEnabled(true);
        generator.setSslEnabled(false);
        generator.setMasqueradeEnabled(false);
        generator.setPrefixes(Set.of(LAN_PREFIX));
        generator.setWireGuardServerEnabled(false);
    }

    private WireGuardProviderRuntimeState state(boolean marks, boolean guard, String mode,
                                                List<String> v6Cidrs, List<String> v6Tunnel,
                                                boolean ipv6Blocked) {
        WireGuardProviderRuntimeState state = new WireGuardProviderRuntimeState();
        state.setState(guard ? "DEGRADED" : (marks ? "CONNECTED" : "DISABLED"));
        state.setActiveProfileId(3);
        state.setActiveProfileName("Work");
        state.setRoute(ROUTE);
        state.setMarksActive(marks);
        state.setGuardActive(guard);
        state.setKillSwitch(guard || marks);
        state.setIpv6Blocked(ipv6Blocked);
        state.setRoutingMode(mode);
        state.setDeviceIds(List.of("dev1"));
        state.setEffectiveIpv4Cidrs(List.of("0.0.0.0/0"));
        state.setEffectiveIpv6Cidrs(v6Cidrs);
        state.setTunnelIpv4Addresses(List.of("10.99.0.2"));
        state.setTunnelIpv6Addresses(v6Tunnel);
        state.setIpv6BlockedDeviceIds(ipv6Blocked ? List.of("dev1") : List.of());
        return state;
    }

    @Test
    void connectedProviderMarksIpv6DevicesAndTunnelAddressAndNatsOnWg1() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IPV6));
        generator.setWireGuardProviderState(state(true, false, "FULL_TUNNEL",
                List.of("::/0"), List.of(TUNNEL_IPV6), false));
        createTablesAndSimulators(generator);

        assertEquals(Action.setMark(ROUTE), mangleVpn.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 443));
        assertEquals(Action.returnFromChain(), mangleVpn.tcpPacket(DEVICE_IPV6, "fe80::1", 443));
        assertEquals(Action.setMark(ROUTE), mangleOutput.tcpPacket(TUNNEL_IPV6, EXTERNAL_IPV6, 53));
        assertEquals(Action.returnFromChain(), mangleOutput.tcpPacket("2001:db8:1::99", EXTERNAL_IPV6, 443));

        natPost.setOutput(PROVIDER_IF);
        assertEquals(Action.masquerade(), natPost.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 443));
        natPost.setOutput(standardInterface);
        assertEquals(Action.returnFromChain(), natPost.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 443));
        natOutput.setOutput(PROVIDER_IF);
        assertEquals(Action.accept(), natOutput.tcpPacket("fe80::eb10", EXTERNAL_IPV6, 53));
        natOutput.setOutput(standardInterface);
        assertEquals(Action.returnFromChain(), natOutput.tcpPacket("fe80::eb10", EXTERNAL_IPV6, 53));

        filterForward.setInput(standardInterface);
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 443));
        assertFalse(filterTable.getChains().stream().anyMatch(c -> "provider-guard".equals(c.getName())));
    }

    @Test
    void startingGuardDropsIpv6TunnelBoundTrafficAllowsLocalAndKeepsDotRejectFirst() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IPV6));
        generator.setWireGuardProviderState(state(false, true, "FULL_TUNNEL",
                List.of("::/0"), List.of(TUNNEL_IPV6), false));
        createTablesAndSimulators(generator);
        filterForward.addSubChain(filterTable.chain("provider-guard"));
        filterForward.setInput(standardInterface);

        assertEquals(Action.drop(), filterForward.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IPV6, "fe80::1", 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IPV6, "2a00:1111::5", 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IPV6, "fe80::eb10", 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket("2001:db8:1::99", EXTERNAL_IPV6, 443));
        assertEquals(Action.rejectWithTcpReset(),
                filterForward.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 853));
        assertEquals(Action.reject(), filterForward.udpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 853));

        // Tunnel-bound marked traffic (Squid/DNS) fails closed in OUTPUT while
        // local/LAN destinations remain reachable.
        assertEquals(Action.drop(), filterOutput.tcpPacket("fe80::eb10", EXTERNAL_IPV6, 443,
                Rule.State.NEW, ROUTE));
        assertEquals(Action.drop(), filterOutput.tcpPacket("2001:db8:1::2", EXTERNAL_IPV6, 443,
                Rule.State.NEW, ROUTE));
        assertEquals(Action.returnFromChain(), filterOutput.tcpPacket("2001:db8:1::2", "2a00:1111::5", 443,
                Rule.State.NEW, ROUTE));
        assertEquals(Action.returnFromChain(), filterOutput.tcpPacket("2001:db8:1::2", EXTERNAL_IPV6, 443));
    }

    @Test
    void guardForCustomIpv6DropsOnlyListedCidrs() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IPV6));
        generator.setWireGuardProviderState(state(false, true, "CUSTOM",
                List.of("2001:db8:abcd::/48"), List.of(), false));
        createTablesAndSimulators(generator);
        filterForward.addSubChain(filterTable.chain("provider-guard"));
        filterForward.setInput(standardInterface);

        assertEquals(Action.drop(), filterForward.tcpPacket(DEVICE_IPV6, "2001:db8:abcd::5", 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 443));
        assertEquals(Action.drop(), filterOutput.tcpPacket("2001:db8:1::2", "2001:db8:abcd::5", 443,
                Rule.State.NEW, ROUTE));
        assertEquals(Action.returnFromChain(), filterOutput.tcpPacket("2001:db8:1::2", EXTERNAL_IPV6, 443,
                Rule.State.NEW, ROUTE));
    }

    @Test
    void ipv6BlockedDropsSelectedDevicesPublicIpv6InInputAndForwardWithoutMarking() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IPV6));
        WireGuardProviderRuntimeState blocked = state(true, false, "FULL_TUNNEL",
                List.of(), List.of(), true);
        generator.setWireGuardProviderState(blocked);
        createTablesAndSimulators(generator);

        filterInput.setInput(standardInterface);
        filterForward.setInput(standardInterface);
        assertEquals(Action.drop(), filterInput.tcpPacket(DEVICE_IPV6, "2001:db8::1", 443));
        assertEquals(Action.drop(), filterForward.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket("2001:db8:1::99", EXTERNAL_IPV6, 443));
        // IPv4-only FULL_TUNNEL never marks selected devices' IPv6 into wg1.
        assertEquals(Action.returnFromChain(), mangleVpn.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 443));
        // NAT66 is still active for IPv4-only provider because IPv4 marks are active.
        natPost.setOutput(PROVIDER_IF);
        assertEquals(Action.masquerade(), natPost.tcpPacket(DEVICE_IPV6, EXTERNAL_IPV6, 443));
    }

    @Test
    void ipv6BlockedDoesNotDropUniqueLocalDeviceAddress() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IPV6_ULA));
        generator.setWireGuardProviderState(state(true, false, "FULL_TUNNEL",
                List.of(), List.of(), true));
        createTablesAndSimulators(generator);
        filterInput.setInput(standardInterface);
        filterForward.setInput(standardInterface);
        assertEquals(Action.returnFromChain(), filterInput.tcpPacket(DEVICE_IPV6_ULA, "2001:db8::1", 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IPV6_ULA, EXTERNAL_IPV6, 443));
    }

    @Test
    void disabledProviderGeneratesNoProviderIpv6Rules() {
        generator.setWireGuardProviderState(new WireGuardProviderRuntimeState());
        createTablesAndSimulators(generator);
        for (Table table : List.of(natTable, filterTable, mangleTable)) {
            String rendered = table.getChains().stream()
                    .flatMap(chain -> chain.getRulesAsStrings().stream())
                    .collect(Collectors.joining("\n"));
            assertFalse(rendered.contains(PROVIDER_IF), rendered);
            assertFalse(rendered.contains("provider-guard"), rendered);
        }
    }
}
