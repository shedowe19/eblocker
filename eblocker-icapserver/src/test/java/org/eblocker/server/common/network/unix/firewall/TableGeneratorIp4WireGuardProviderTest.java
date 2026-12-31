package org.eblocker.server.common.network.unix.firewall;

import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anySet;

class TableGeneratorIp4WireGuardProviderTest extends TableGeneratorTestBase {

    private static final String PROVIDER_IF = "wg1";
    private static final String EBLOCKER_IP = "192.168.1.2";
    private static final String OTHER_LOCAL = "192.168.1.23";
    private static final String EXTERNAL = "4.3.2.1";
    private static final String DEVICE_IP = "192.168.1.50";
    private static final String TUNNEL_IP = "10.99.0.2";
    private static final int ROUTE = 7;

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
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(Collections.emptyList());
        anonVpnClients = Set.of();
        generator.setOwnIpAddress(EBLOCKER_IP);
        generator.setNetworkMask("255.255.255.0");
        generator.setGatewayIpAddress("192.168.1.1");
        generator.setDnsEnabled(true);
        generator.setSslEnabled(false);
        generator.setMasqueradeEnabled(false);
        generator.setMobileVpnServerEnabled(false);
        generator.setWireGuardServerEnabled(false);
    }

    private WireGuardProviderRuntimeState state(boolean marks, boolean guard, String mode, List<String> cidrs) {
        WireGuardProviderRuntimeState state = new WireGuardProviderRuntimeState();
        state.setState(guard ? "STARTING" : (marks ? "CONNECTED" : "DISABLED"));
        state.setActiveProfileId(3);
        state.setActiveProfileName("Work");
        state.setRoute(ROUTE);
        state.setMarksActive(marks);
        state.setGuardActive(guard);
        state.setKillSwitch(guard || marks);
        state.setRoutingMode(mode);
        state.setDeviceIds(List.of("dev1"));
        state.setEffectiveIpv4Cidrs(cidrs);
        state.setTunnelIpv4Addresses(List.of(TUNNEL_IP));
        return state;
    }

    @Test
    void connectedProviderMarksDevicesTunnelAddressAndNatsOnWg1() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IP));
        generator.setMasqueradeEnabled(false);
        generator.setWireGuardProviderState(state(true, false, "FULL_TUNNEL", List.of("0.0.0.0/0")));
        createTablesAndSimulators(generator);

        assertEquals(Action.setMark(ROUTE), mangleVpn.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        assertEquals(Action.setMark(ROUTE), mangleOutput.tcpPacket(TUNNEL_IP, EXTERNAL, 53));
        assertEquals(Action.returnFromChain(), mangleVpn.tcpPacket("192.168.1.99", EXTERNAL, 443));

        natPost.setOutput(PROVIDER_IF);
        assertEquals(Action.masquerade(), natPost.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        natPost.setOutput(standardInterface);
        assertEquals(Action.returnFromChain(), natPost.tcpPacket(DEVICE_IP, EXTERNAL, 443));

        natOutput.setOutput(PROVIDER_IF);
        assertEquals(Action.accept(), natOutput.tcpPacket(EBLOCKER_IP, EXTERNAL, 53));
        natOutput.setOutput(standardInterface);
        assertEquals(Action.returnFromChain(), natOutput.tcpPacket(EBLOCKER_IP, EXTERNAL, 53));

        // Guard inactive while connected: normal forwarding policies apply.
        filterForward.setInput(standardInterface);
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        assertFalse(filterTable.getChains().stream().anyMatch(c -> "provider-guard".equals(c.getName())));
    }

    @Test
    void startingGuardDropsTunnelBoundTrafficButAllowsLanGatewayAndKeepsDotRejectFirst() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IP));
        generator.setWireGuardProviderState(state(false, true, "FULL_TUNNEL", List.of("0.0.0.0/0")));
        createTablesAndSimulators(generator);
        filterForward.addSubChain(filterTable.chain("provider-guard"));
        filterForward.setInput(standardInterface);

        assertEquals(Action.drop(), filterForward.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        assertEquals(Action.drop(), filterForward.tcpPacket(DEVICE_IP, "10.1.2.3", 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IP, "192.168.1.23", 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IP, "192.168.1.1", 53));
        assertEquals(Action.rejectWithTcpReset(),
                filterForward.tcpPacket(DEVICE_IP, EXTERNAL, 853, Rule.State.NEW));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket("192.168.1.99", EXTERNAL, 443));
        assertTrue(filterTable.getChains().stream().anyMatch(c -> "provider-guard".equals(c.getName())));
    }

    @Test
    void errorStateGuardWithPreservedInputsStillDropsSelectedDevices() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IP));
        WireGuardProviderRuntimeState state = state(false, true, "FULL_TUNNEL", List.of("0.0.0.0/0"));
        state.setState("ERROR");
        generator.setWireGuardProviderState(state);
        createTablesAndSimulators(generator);
        filterForward.addSubChain(filterTable.chain("provider-guard"));
        filterForward.setInput(standardInterface);

        assertEquals(Action.drop(), filterForward.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IP, "192.168.1.23", 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket("192.168.1.99", EXTERNAL, 443));
    }

    @Test
    void guardForCustomModeDropsOnlyListedCidrs() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IP));
        generator.setWireGuardProviderState(state(false, true, "CUSTOM", List.of("10.0.0.0/8")));
        createTablesAndSimulators(generator);
        filterForward.addSubChain(filterTable.chain("provider-guard"));
        filterForward.setInput(standardInterface);

        assertEquals(Action.drop(), filterForward.tcpPacket(DEVICE_IP, "10.20.30.40", 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IP, "192.168.1.23", 443));
    }

    @Test
    void generatorExcludesDevicesMarkedByTorOrVpnConnect() {
        Mockito.when(deviceIpFilter.getDevicesIps(Set.of("dev1", "dev2"))).thenReturn(
                List.of(DEVICE_IP, "192.168.1.51"));
        Mockito.when(deviceIpFilter.getTorDevicesIps()).thenReturn(List.of(DEVICE_IP));
        OpenVpnClientState vpn = new OpenVpnClientState();
        vpn.setId(2);
        vpn.setDevices(Set.of("vpnDevice"));
        vpn.setState(OpenVpnClientState.State.ACTIVE);
        vpn.setRoute(9);
        vpn.setVirtualInterfaceName("tun33");
        Mockito.when(deviceIpFilter.getDevicesIps(Set.of("vpnDevice"))).thenReturn(List.of("192.168.1.52"));
        anonVpnClients = Set.of(vpn);

        WireGuardProviderRuntimeState state = state(true, false, "FULL_TUNNEL", List.of("0.0.0.0/0"));
        state.setDeviceIds(List.of("dev1", "dev2"));
        generator.setWireGuardProviderState(state);
        createTablesAndSimulators(generator);

        assertEquals(Action.setMark(ROUTE), mangleVpn.tcpPacket("192.168.1.51", EXTERNAL, 443));
        assertEquals(Action.returnFromChain(), mangleVpn.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        assertEquals(Action.setMark(9), mangleVpn.tcpPacket("192.168.1.52", EXTERNAL, 443));

        filterTable = generator.generateFilterTable(deviceIpFilter, anonVpnClients);
        Simulator forward = new Simulator(filterTable.chain("FORWARD"));
        forward.addSubChain(filterTable.chain("provider-guard"));
        forward.setInput(standardInterface);
        // Tor device is not in provider-guard (it falls through to the existing Tor reject).
        assertEquals(Action.reject(), forward.tcpPacket(DEVICE_IP, EXTERNAL, 443));
    }

    @Test
    void guardOutputDropsMarkedSquidAndDnsTrafficButAllowsLocalGatewayAndUnmarked() {
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IP));
        WireGuardProviderRuntimeState fullGuard = state(true, true, "FULL_TUNNEL", List.of("0.0.0.0/0"));
        fullGuard.setDnsServerAddresses(List.of("10.99.0.53"));
        generator.setWireGuardProviderState(fullGuard);
        createTablesAndSimulators(generator);
        filterForward.addSubChain(filterTable.chain("provider-guard"));
        filterForward.setInput(standardInterface);

        assertEquals(Action.drop(), filterOutput.tcpPacket(EBLOCKER_IP, EXTERNAL, 443,
                Rule.State.NEW, ROUTE));
        // Unmarked CoreDNS queries routed by destination policy rules fail closed on UDP/TCP 53 only.
        assertEquals(Action.drop(), filterOutput.tcpPacket(EBLOCKER_IP, "10.99.0.53", 53));
        assertEquals(Action.drop(), filterOutput.udpPacket(EBLOCKER_IP, "10.99.0.53", 53));
        assertEquals(Action.returnFromChain(), filterOutput.tcpPacket(EBLOCKER_IP, "10.99.0.53", 443));
        assertEquals(Action.returnFromChain(), filterOutput.udpPacket(EBLOCKER_IP, "10.99.0.53", 123));
        assertEquals(Action.returnFromChain(), filterOutput.tcpPacket(EBLOCKER_IP, OTHER_LOCAL, 443,
                Rule.State.NEW, ROUTE));
        assertEquals(Action.returnFromChain(), filterOutput.tcpPacket(EBLOCKER_IP, "192.168.1.1", 53,
                Rule.State.NEW, ROUTE));
        assertEquals(Action.returnFromChain(), filterOutput.tcpPacket(EBLOCKER_IP, "127.0.0.1", 53,
                Rule.State.NEW, ROUTE));
        assertEquals(Action.returnFromChain(), filterOutput.tcpPacket(EBLOCKER_IP, EXTERNAL, 443));

        generator.setWireGuardProviderState(state(true, true, "CUSTOM", List.of("10.0.0.0/8")));
        createTablesAndSimulators(generator);
        filterForward.addSubChain(filterTable.chain("provider-guard"));
        filterForward.setInput(standardInterface);
        assertEquals(Action.drop(), filterOutput.tcpPacket(EBLOCKER_IP, "10.20.30.40", 443,
                Rule.State.NEW, ROUTE));
        assertEquals(Action.returnFromChain(), filterOutput.tcpPacket(EBLOCKER_IP, EXTERNAL, 443,
                Rule.State.NEW, ROUTE));
    }

    @Test
    void providerQuicIsRejectedForSelectedSslDevicesInTunnelGuardAndFallbackStates() {
        generator.setSslEnabled(true);
        Mockito.when(deviceIpFilter.getSslEnabledDevicesIps()).thenReturn(List.of(DEVICE_IP, "192.168.1.60"));
        Mockito.when(deviceIpFilter.getDevicesIps(anySet())).thenReturn(List.of(DEVICE_IP));

        WireGuardProviderRuntimeState connected = state(true, false, "FULL_TUNNEL", List.of("0.0.0.0/0"));
        generator.setWireGuardProviderState(connected);
        createTablesAndSimulators(generator);
        natPre.setInput(standardInterface);
        filterForward.setInput(standardInterface);
        // Selected SSL device HTTP/3 is not redirected to the QUIC proxy and is rejected in FORWARD.
        assertEquals(Action.returnFromChain(), natPre.udpPacket(DEVICE_IP, EXTERNAL, 443));
        assertEquals(Action.redirectTo(EBLOCKER_IP, quicProxyPort),
                natPre.udpPacket("192.168.1.60", EXTERNAL, 443));
        assertEquals(Action.reject(), filterForward.udpPacket(DEVICE_IP, EXTERNAL, 443));
        assertEquals(Action.returnFromChain(), filterForward.udpPacket("192.168.1.60", EXTERNAL, 443));
        // LAN/private QUIC remains accepted (matches IPv6 local/LAN QUIC returns).
        assertEquals(Action.accept(), filterForward.udpPacket(DEVICE_IP, "192.168.1.9", 443));

        // DEGRADED killSwitch=true keeps blocking QUIC (guard + marks active).
        WireGuardProviderRuntimeState guarded = state(true, true, "FULL_TUNNEL", List.of("0.0.0.0/0"));
        generator.setWireGuardProviderState(guarded);
        createTablesAndSimulators(generator);
        natPre.setInput(standardInterface);
        filterForward.addSubChain(filterTable.chain("provider-guard"));
        filterForward.setInput(standardInterface);
        assertEquals(Action.returnFromChain(), natPre.udpPacket(DEVICE_IP, EXTERNAL, 443));
        assertEquals(Action.drop(), filterForward.udpPacket(DEVICE_IP, EXTERNAL, 443));

        // DEGRADED killSwitch=false falls back to WAN (documented fail-open).
        WireGuardProviderRuntimeState fallenOpen = state(false, false, "FULL_TUNNEL", List.of("0.0.0.0/0"));
        generator.setWireGuardProviderState(fallenOpen);
        createTablesAndSimulators(generator);
        natPre.setInput(standardInterface);
        assertEquals(Action.redirectTo(EBLOCKER_IP, quicProxyPort),
                natPre.udpPacket(DEVICE_IP, EXTERNAL, 443));
    }

    @Test
    void disabledProviderGeneratesNoProviderRules() {
        generator.setWireGuardProviderState(new WireGuardProviderRuntimeState());
        createTablesAndSimulators(generator);
        filterForward.setInput(standardInterface);
        assertEquals(Action.returnFromChain(), filterForward.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        assertEquals(Action.returnFromChain(), mangleVpn.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        natPost.setOutput(PROVIDER_IF);
        assertEquals(Action.returnFromChain(), natPost.tcpPacket(DEVICE_IP, EXTERNAL, 443));
        natOutput.setOutput(PROVIDER_IF);
        assertEquals(Action.returnFromChain(), natOutput.tcpPacket(EBLOCKER_IP, EXTERNAL, 53));
        assertTrue(filterTable.getChains().stream().noneMatch(c -> "provider-guard".equals(c.getName())));
        for (String rule : natTable.chain("POSTROUTING").getRulesAsStrings()) {
            assertFalse(rule.contains(PROVIDER_IF), rule);
        }
    }
}
