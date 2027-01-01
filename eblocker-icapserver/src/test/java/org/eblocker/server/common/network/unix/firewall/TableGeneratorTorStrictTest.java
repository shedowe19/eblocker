package org.eblocker.server.common.network.unix.firewall;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.tor.TorPathState;
import org.eblocker.server.http.service.ParentalControlAccessRestrictionsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableGeneratorTorStrictTest extends TableGeneratorTestBase {

    private static final String EBLOCKER_IP4 = "192.168.1.2";
    private static final String EBLOCKER_IP6 = "fe80::eb10";
    private static final String STRICT_IP4 = "192.168.1.50";
    private static final String STRICT_SSL_IP4 = "192.168.1.51";
    private static final String NON_STRICT_TOR_IP4 = "192.168.1.52";
    private static final String OTHER_IP4 = "192.168.1.23";
    private static final String EXTERNAL_IP4 = "4.3.2.1";
    private static final String STRICT_IP6 = "2a00:1111::50";
    private static final String STRICT_LOCAL_IP6 = "fe80::50";
    private static final String STRICT_MAC = "50:00:00:00:00:50";
    private static final String STRICT_SSL_MAC = "50:00:00:00:00:51";
    private static final String NON_STRICT_TOR_MAC = "50:00:00:00:00:52";
    private static final String EXTERNAL_IP6 = "2a00:eeee::1";

    private TableGeneratorIp4 generatorIp4;
    private TableGeneratorIp6 generatorIp6;
    private IpAddressFilter filterIp4;
    private IpAddressFilter filterIp6;

    @BeforeEach
    void setUp() {
        generatorIp4 = new TableGeneratorIp4(standardInterface, mobileVpnInterface,
                "10.8.0.0", "255.255.255.0",
                proxyPort, proxyHTTPSPort, quicProxyPort, 13, httpPort, httpsPort,
                "169.254.93.109", parentalControlRedirectHttpPort, parentalControlRedirectHttpsPort,
                "169.254.94.109", "malware", 1194, localDnsPort, torPort, torDnsPort, torMark);
        generatorIp4.setOwnIpAddress(EBLOCKER_IP4);
        generatorIp4.setNetworkMask("255.255.255.0");
        generatorIp4.setGatewayIpAddress("192.168.1.1");
        generatorIp4.setDnsEnabled(true);
        generatorIp4.setSslEnabled(true);
        generatorIp4.setMasqueradeEnabled(true);
        generatorIp4.setMobileVpnServerEnabled(false);

        generatorIp6 = new TableGeneratorIp6(standardInterface, mobileVpnInterface, httpPort, httpsPort,
                proxyPort, proxyHTTPSPort, quicProxyPort, proxyHTTPSMacPort, localDnsPort,
                "malware6", torPort, torDnsPort, torMark);
        generatorIp6.setOwnIpAddress(EBLOCKER_IP6);
        generatorIp6.setPrefixes(Set.of("2a00:1111::/64"));
        generatorIp6.setDnsEnabled(true);
        generatorIp6.setSslEnabled(true);

        Device strict = device("500000000050", true, Ip4Address.parse(STRICT_IP4), Ip6Address.parse(STRICT_IP6));
        strict.setUseAnonymizationService(true);
        strict.setRouteThroughTor(true);
        strict.setTorStrictMode(true);
        Device strictSsl = device("500000000051", true, Ip4Address.parse(STRICT_SSL_IP4), Ip6Address.parse(STRICT_LOCAL_IP6));
        strictSsl.setUseAnonymizationService(true);
        strictSsl.setRouteThroughTor(true);
        strictSsl.setTorStrictMode(true);
        strictSsl.setSslEnabled(true);
        Device nonStrictTor = device("500000000052", true, Ip4Address.parse(NON_STRICT_TOR_IP4), Ip6Address.parse("2a00:1111::52"));
        nonStrictTor.setUseAnonymizationService(true);
        nonStrictTor.setRouteThroughTor(true);
        Device plain = device("500000000053", true, Ip4Address.parse(OTHER_IP4), Ip6Address.parse("2a00:1111::53"));

        ParentalControlAccessRestrictionsService restrictions = Mockito.mock(ParentalControlAccessRestrictionsService.class);
        Mockito.when(restrictions.isAccessPermitted(Mockito.any())).thenReturn(true);
        Set<Device> allDevices = Set.of(strict, strictSsl, nonStrictTor, plain);
        filterIp4 = new IpAddressFilter(allDevices, IpAddress::isIpv4, restrictions);
        filterIp6 = new IpAddressFilter(allDevices, IpAddress::isIpv6, restrictions);
    }

    private Device device(String mac, boolean enabled, Ip4Address ip4, Ip6Address ip6) {
        Device device = new Device();
        device.setId("device:" + mac);
        device.setEnabled(enabled);
        device.setIpAddresses(List.of(ip4, ip6));
        return device;
    }

    private TorStrictFirewallSnapshot snapshot(TorPathState state) {
        return new TorStrictFirewallSnapshot(state,
                List.of(STRICT_IP4, STRICT_SSL_IP4),
                List.of(STRICT_IP6, STRICT_LOCAL_IP6),
                List.of(STRICT_MAC, STRICT_SSL_MAC),
                List.of(EBLOCKER_IP4),
                List.of(EBLOCKER_IP6));
    }

    @Test
    void strictGettersOnlyIncludeEnabledTorStrictDevicesAndExcludeGatewayEblocker() {
        assertEquals(Set.of(STRICT_IP4, STRICT_SSL_IP4), Set.copyOf(filterIp4.getStrictTorDevicesIps()));
        assertEquals(Set.of(STRICT_MAC, STRICT_SSL_MAC), Set.copyOf(filterIp4.getStrictTorDevicesMacs()));
        assertEquals(Set.of(STRICT_IP6, STRICT_LOCAL_IP6), Set.copyOf(filterIp6.getStrictTorDevicesIps()));
        assertFalse(filterIp4.getStrictTorDevicesIps().contains(NON_STRICT_TOR_IP4));

        Device disabled = device("500000000054", false, Ip4Address.parse("192.168.1.54"), Ip6Address.parse("2a00:1111::54"));
        disabled.setUseAnonymizationService(true);
        disabled.setRouteThroughTor(true);
        disabled.setTorStrictMode(true);
        Device gateway = device("500000000055", true, Ip4Address.parse("192.168.1.1"), Ip6Address.parse("2a00:1111::55"));
        gateway.setIsGateway(true);
        gateway.setUseAnonymizationService(true);
        gateway.setRouteThroughTor(true);
        gateway.setTorStrictMode(true);
        Device eblocker = device("500000000056", true, Ip4Address.parse(EBLOCKER_IP4), Ip6Address.parse(EBLOCKER_IP6));
        eblocker.setIsEblocker(true);
        eblocker.setUseAnonymizationService(true);
        eblocker.setRouteThroughTor(true);
        eblocker.setTorStrictMode(true);
        ParentalControlAccessRestrictionsService restrictions = Mockito.mock(ParentalControlAccessRestrictionsService.class);
        Mockito.when(restrictions.isAccessPermitted(Mockito.any())).thenReturn(true);
        IpAddressFilter filter = new IpAddressFilter(Set.of(disabled, gateway, eblocker), org.eblocker.server.common.data.IpAddress::isIpv4, restrictions);
        assertTrue(filter.getStrictTorDevicesIps().isEmpty());
        assertTrue(filter.getStrictTorDevicesMacs().isEmpty());
    }

    @Test
    void ipv4ActiveDropsQuicOnlyAndJumpsTorStrictBeforeVpnRouter() {
        generatorIp4.setTorStrictState(snapshot(TorPathState.ACTIVE));
        Table mangle = generatorIp4.generateMangleTable(filterIp4, Set.of());
        List<Rule> preRouting = mangle.chain("PREROUTING").getRules();
        assertTrue(preRouting.get(0).toString().contains("-j TOR-STRICT"), preRouting.get(0).toString());
        assertTrue(preRouting.get(1).toString().contains("-j vpn-router"), preRouting.get(1).toString());
        assertTrue(mangle.chain("OUTPUT").getRules().get(0).toString().contains("-j vpn-router"));

        Chain strict = mangle.chain("TOR-STRICT");
        List<String> rules = strict.getRulesAsStrings();
        assertTrue(rules.contains("-s " + STRICT_IP4 + " -p udp -m udp --dport 443 -j DROP"), rules.toString());
        assertTrue(rules.contains("-s " + STRICT_IP4 + " -j RETURN"), rules.toString());
        assertTrue(rules.contains("-s " + STRICT_SSL_IP4 + " -p udp -m udp --dport 443 -j DROP"), rules.toString());
        assertTrue(rules.contains("-s " + STRICT_SSL_IP4 + " -j RETURN"), rules.toString());
        assertTrue(rules.contains("-m mac --mac-source " + STRICT_MAC + " -j DROP"), rules.toString());
        assertTrue(rules.contains("-m mac --mac-source " + STRICT_SSL_MAC + " -j DROP"), rules.toString());
        assertFalse(rules.stream().anyMatch(r -> r.contains(NON_STRICT_TOR_IP4)), rules.toString());
        assertFalse(rules.stream().anyMatch(r -> r.contains(NON_STRICT_TOR_MAC)), rules.toString());
        assertFalse(rules.stream().anyMatch(r -> r.contains("-i ")), rules.toString());
        String dhcpRule = "-s 0.0.0.0 -d 255.255.255.255 -m mac --mac-source " + STRICT_MAC
                + " -p udp -m udp --sport 68 --dport 67 -j RETURN";
        assertTrue(rules.contains(dhcpRule), rules.toString());
        assertTrue(rules.contains("-s 0.0.0.0 -d 192.168.1.255 -m mac --mac-source " + STRICT_MAC
                + " -p udp -m udp --sport 68 --dport 67 -j RETURN"), rules.toString());
        assertTrue(rules.contains("-s 0.0.0.0 -d 192.168.1.1 -m mac --mac-source " + STRICT_MAC
                + " -p udp -m udp --sport 68 --dport 67 -j RETURN"), rules.toString());
        assertTrue(rules.contains("-s 0.0.0.0 -d 192.168.1.2 -m mac --mac-source " + STRICT_MAC
                + " -p udp -m udp --sport 68 --dport 67 -j RETURN"), rules.toString());
        int lastIpRule = Math.max(rules.indexOf("-s " + STRICT_IP4 + " -j RETURN"),
                rules.indexOf("-s " + STRICT_SSL_IP4 + " -j RETURN"));
        int firstDhcp = rules.indexOf(dhcpRule);
        int firstMacDrop = rules.indexOf("-m mac --mac-source " + STRICT_MAC + " -j DROP");
        assertTrue(lastIpRule < firstDhcp && firstDhcp < firstMacDrop,
                "known-IP rules then DHCP exception then MAC drops: " + rules);

        Simulator sim = new Simulator(mangle.chain("PREROUTING"));
        sim.addSubChain(strict);
        sim.addSubChain(mangle.chain("vpn-router"));
        sim.setInput(standardInterface);
        assertEquals(Action.drop(), sim.udpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
        assertEquals(Action.drop(), sim.udpPacket(STRICT_IP4, OTHER_IP4, 443), "QUIC dropped on LAN too");
        assertEquals(Action.returnFromChain(), sim.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
        assertEquals(Action.returnFromChain(), sim.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 443));
        assertEquals(Action.returnFromChain(), sim.udpPacket(NON_STRICT_TOR_IP4, EXTERNAL_IP4, 443));
        // Unknown/secondary/spoofed IPv4 from a strict device MAC is dropped in ACTIVE (incl. LAN/admin/DNS).
        assertEquals(Action.drop(), sim.tcpPacket("192.168.1.222", EXTERNAL_IP4, 443, STRICT_MAC));
        assertEquals(Action.drop(), sim.tcpPacket("192.168.1.222", OTHER_IP4, 80, STRICT_MAC));
        assertEquals(Action.drop(), sim.tcpPacket("192.168.1.222", EBLOCKER_IP4, 443, STRICT_MAC));
        assertEquals(Action.drop(), sim.udpPacket("192.168.1.222", EBLOCKER_IP4, 53, STRICT_MAC));
        assertEquals(Action.returnFromChain(), sim.tcpPacket("192.168.1.222", EXTERNAL_IP4, 443, NON_STRICT_TOR_MAC));
        // ACTIVE-only DHCP client exception opens only UDP 68->67 from 0.0.0.0 to DHCP destinations.
        assertEquals(Action.returnFromChain(), sim.udpPacket("0.0.0.0", "255.255.255.255", 67, 68, STRICT_MAC));
        assertEquals(Action.returnFromChain(), sim.udpPacket("0.0.0.0", "192.168.1.255", 67, 68, STRICT_MAC));
        assertEquals(Action.returnFromChain(), sim.udpPacket("0.0.0.0", "192.168.1.1", 67, 68, STRICT_MAC));
        assertEquals(Action.returnFromChain(), sim.udpPacket("0.0.0.0", "192.168.1.2", 67, 68, STRICT_MAC));
        assertEquals(Action.drop(), sim.udpPacket("0.0.0.0", EXTERNAL_IP4, 67, 68, STRICT_MAC));
        assertEquals(Action.drop(), sim.udpPacket("0.0.0.0", "255.255.255.255", 67, 69, STRICT_MAC));
        assertEquals(Action.returnFromChain(), sim.udpPacket("0.0.0.0", "255.255.255.255", 67, 68, NON_STRICT_TOR_MAC));
    }

    @Test
    void ipv4OutageAndUnknownBlockAllExceptDnsToEblocker() {
        String outageRules = outageRules(TorPathState.OUTAGE);
        String unknownRules = outageRules(TorPathState.UNKNOWN);
        assertEquals(outageRules, unknownRules);

        generatorIp4.setTorStrictState(snapshot(TorPathState.OUTAGE));
        Table mangle = generatorIp4.generateMangleTable(filterIp4, Set.of());
        Chain strict = mangle.chain("TOR-STRICT");
        List<String> rules = strict.getRulesAsStrings();
        int dnsUdp = rules.indexOf("-s " + STRICT_IP4 + " -d " + EBLOCKER_IP4 + " -p udp -m udp --dport 53 -j RETURN");
        int dnsTcp = rules.indexOf("-s " + STRICT_IP4 + " -d " + EBLOCKER_IP4 + " -p tcp -m tcp --dport 53 -j RETURN");
        int drop = rules.indexOf("-s " + STRICT_IP4 + " -j DROP");
        assertTrue(dnsUdp >= 0 && dnsTcp >= 0 && drop >= 0, rules.toString());
        assertTrue(dnsUdp < drop && dnsTcp < drop, "DNS exceptions must precede the strict drop");
        assertTrue(rules.contains("-m mac --mac-source " + STRICT_MAC + " -j DROP"), rules.toString());
        assertFalse(rules.stream().anyMatch(r -> r.contains("--sport 68")), "no DHCP exception in OUTAGE: " + rules);
        assertFalse(rules.stream().anyMatch(r -> r.contains(NON_STRICT_TOR_IP4)), rules.toString());
        assertFalse(rules.stream().anyMatch(r -> r.contains(NON_STRICT_TOR_MAC)), rules.toString());
        assertFalse(rules.stream().anyMatch(r -> r.contains("-i ")), rules.toString());

        Simulator sim = new Simulator(mangle.chain("PREROUTING"));
        sim.addSubChain(strict);
        sim.addSubChain(mangle.chain("vpn-router"));
        sim.setInput(standardInterface);
        assertEquals(Action.returnFromChain(), sim.udpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
        assertEquals(Action.returnFromChain(), sim.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
        assertEquals(Action.drop(), sim.udpPacket(STRICT_IP4, EXTERNAL_IP4, 53));
        assertEquals(Action.drop(), sim.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
        assertEquals(Action.drop(), sim.tcpPacket(STRICT_IP4, OTHER_IP4, 80), "LAN blocked on outage");
        assertEquals(Action.drop(), sim.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 443), "admin blocked on outage");
        assertEquals(Action.returnFromChain(), sim.tcpPacket(NON_STRICT_TOR_IP4, EXTERNAL_IP4, 443));
        // Unknown IPv4 from a strict MAC is dropped in OUTAGE too (incl. DNS/LAN/admin).
        assertEquals(Action.drop(), sim.udpPacket("192.168.1.222", EBLOCKER_IP4, 53, STRICT_MAC));
        assertEquals(Action.drop(), sim.tcpPacket("192.168.1.222", OTHER_IP4, 80, STRICT_MAC));
        assertEquals(Action.drop(), sim.tcpPacket("192.168.1.222", EBLOCKER_IP4, 443, STRICT_MAC));
        assertEquals(Action.returnFromChain(), sim.udpPacket("192.168.1.222", EBLOCKER_IP4, 53, NON_STRICT_TOR_MAC));
        // OUTAGE drop-all includes DHCP (no DHCP exception per Q1).
        assertEquals(Action.drop(), sim.udpPacket("0.0.0.0", "255.255.255.255", 67, 68, STRICT_MAC));
    }

    private String outageRules(TorPathState state) {
        generatorIp4.setTorStrictState(snapshot(state));
        return String.join("\n", generatorIp4.generateMangleTable(filterIp4, Set.of())
                .chain("TOR-STRICT").getRulesAsStrings());
    }

    @Test
    void strictWithProviderAndSslKeepsTorStrictFirstAndProviderRulesIntact() {
        org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState state =
                new org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState();
        state.setState("CONNECTED");
        state.setActiveProfileId(3);
        state.setRoute(7);
        state.setMarksActive(true);
        state.setGuardActive(false);
        state.setRoutingMode("FULL_TUNNEL");
        state.setDeviceIds(List.of("device:500000000053"));
        state.setEffectiveIpv4Cidrs(List.of("0.0.0.0/0"));
        state.setTunnelIpv4Addresses(List.of("10.99.0.2"));
        generatorIp4.setWireGuardProviderState(state);
        generatorIp4.setTorStrictState(snapshot(TorPathState.ACTIVE));
        Table mangle = generatorIp4.generateMangleTable(filterIp4, Set.of());
        List<Rule> pre = mangle.chain("PREROUTING").getRules();
        assertTrue(pre.get(0).toString().contains("-j TOR-STRICT"));
        assertTrue(pre.get(1).toString().contains("-j vpn-router"));
        assertTrue(mangle.chain("TOR-STRICT").getRulesAsStrings().stream()
                .anyMatch(r -> r.contains(STRICT_SSL_IP4) && r.contains("--dport 443")));
        assertFalse(mangle.chain("vpn-router").getRulesAsStrings().isEmpty());

        Table filter = generatorIp4.generateFilterTable(filterIp4, Set.of());
        Table nat = generatorIp4.generateNatTable(filterIp4, Set.of());
        assertFalse(filter.getChains().isEmpty());
        assertFalse(nat.getChains().isEmpty());
    }

    @Test
    void ipv6AlwaysBlocksMacAndIpExceptDnsToEblockerAndNd() {
        List<String> ndDestinations = List.of("fe80::/10", EBLOCKER_IP6, "ff02::/16");
        for (TorPathState state : List.of(TorPathState.ACTIVE, TorPathState.OUTAGE, TorPathState.UNKNOWN)) {
            generatorIp6.setTorStrictState(snapshot(state));
            Table mangle = generatorIp6.generateMangleTable(filterIp6, Set.of());
            List<Rule> pre = mangle.chain("PREROUTING").getRules();
            assertTrue(pre.get(0).toString().contains("-j TOR-STRICT"));
            assertTrue(pre.get(1).toString().contains("-j vpn-router"));
            List<String> rules = mangle.chain("TOR-STRICT").getRulesAsStrings();

            // F1: DNS to eBlocker is allowed ONLY for the known device IPv6 addresses, never by MAC.
            for (String ip : List.of(STRICT_IP6, STRICT_LOCAL_IP6)) {
                assertTrue(rules.contains("-s " + ip + " -d " + EBLOCKER_IP6 + " -p udp -m udp --dport 53 -j RETURN"), rules.toString());
                assertTrue(rules.contains("-s " + ip + " -d " + EBLOCKER_IP6 + " -p tcp -m tcp --dport 53 -j RETURN"), rules.toString());
            }
            assertFalse(rules.stream().anyMatch(r -> r.contains("--mac-source") && r.contains("--dport 53")),
                    "no MAC-based DNS exception: " + rules);

            // F6: ND/RS/NA allowed by MAC and known IP, restricted to link-local/eBlocker/multicast destinations.
            for (String type : List.of("133", "134", "135", "136")) {
                for (String destination : ndDestinations) {
                    assertTrue(rules.contains("-d " + destination + " -m mac --mac-source " + STRICT_MAC
                            + " -p icmpv6 --icmpv6-type " + type + " -j RETURN"), rules.toString());
                    assertTrue(rules.contains("-s " + STRICT_IP6 + " -d " + destination
                            + " -p icmpv6 --icmpv6-type " + type + " -j RETURN"), rules.toString());
                }
            }
            for (String rule : rules) {
                if (rule.contains("--icmpv6-type")) {
                    assertTrue(ndDestinations.stream().anyMatch(destination -> rule.contains("-d " + destination + " ")),
                            "ND rule must be destination-restricted: " + rule);
                }
            }
            assertTrue(rules.contains("-m mac --mac-source " + STRICT_MAC + " -j DROP"), rules.toString());
            assertTrue(rules.contains("-s " + STRICT_IP6 + " -j DROP"), rules.toString());
            assertTrue(rules.contains("-s " + STRICT_LOCAL_IP6 + " -j DROP"), rules.toString());
            int lastDns = rules.indexOf("-s " + STRICT_LOCAL_IP6 + " -d " + EBLOCKER_IP6 + " -p tcp -m tcp --dport 53 -j RETURN");
            int firstDrop = Math.min(rules.indexOf("-s " + STRICT_IP6 + " -j DROP"),
                    rules.indexOf("-s " + STRICT_LOCAL_IP6 + " -j DROP"));
            int lastIpDrop = Math.max(rules.indexOf("-s " + STRICT_IP6 + " -j DROP"),
                    rules.indexOf("-s " + STRICT_LOCAL_IP6 + " -j DROP"));
            int firstMacDrop = rules.indexOf("-m mac --mac-source " + STRICT_MAC + " -j DROP");
            assertTrue(lastDns < firstDrop, "DNS exceptions must precede drops");
            assertTrue(firstMacDrop > lastIpDrop, "known IP drop rules precede MAC drops");
            assertFalse(rules.stream().anyMatch(r -> r.contains(NON_STRICT_TOR_MAC)), rules.toString());

            Simulator sim = new Simulator(mangle.chain("PREROUTING"));
            sim.addSubChain(mangle.chain("TOR-STRICT"));
            sim.setInput(standardInterface);
            assertEquals(Action.returnFromChain(), sim.udpPacket(STRICT_IP6, EBLOCKER_IP6, 53));
            assertEquals(Action.returnFromChain(), sim.tcpPacket(STRICT_IP6, EBLOCKER_IP6, 53));
            assertEquals(Action.drop(), sim.tcpPacket(STRICT_IP6, EXTERNAL_IP6, 443));
            assertEquals(Action.drop(), sim.tcpPacket(STRICT_IP6, OTHER_IP4, 80));
            // F1: unknown/rotating IPv6 source of a strict MAC cannot use IPv6 DNS or egress.
            assertEquals(Action.drop(), sim.udpPacket("2a00:1111::beef", EBLOCKER_IP6, 53, STRICT_MAC));
            assertEquals(Action.drop(), sim.tcpPacket("2a00:1111::beef", EBLOCKER_IP6, 53, STRICT_MAC));
            assertEquals(Action.drop(), sim.tcpPacket("2a00:1111::beef", EXTERNAL_IP6, 443, STRICT_MAC));
            assertEquals(Action.drop(), sim.tcpPacket("2a00:1111::beef", OTHER_IP4, 80, STRICT_MAC));
            assertEquals(Action.returnFromChain(), sim.udpPacket("2a00:1111::beef", EXTERNAL_IP6, 53, NON_STRICT_TOR_MAC));
        }
    }

    @Test
    void ipv4ProbeIngressRedirectsOnlyStrictDeviceDnsAndTorTraffic() {
        generatorIp4.setTorStrictState(snapshot(TorPathState.ACTIVE));
        Table nat = generatorIp4.generateNatTable(filterIp4, Set.of());
        Table filter = generatorIp4.generateFilterTable(filterIp4, Set.of());
        String probeIf = TableGeneratorBase.TOR_PROBE_INTERFACE;

        Simulator natProbe = new Simulator(nat.chain("PREROUTING"));
        natProbe.setInput(probeIf);
        // Known strict-device sources get the LAN-equivalent eBlocker DNS redirect.
        assertEquals(Action.redirectTo(EBLOCKER_IP4, localDnsPort),
                natProbe.udpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
        assertEquals(Action.redirectTo(EBLOCKER_IP4, localDnsPort),
                natProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
        assertEquals(Action.redirectTo(EBLOCKER_IP4, localDnsPort),
                natProbe.udpPacket(STRICT_SSL_IP4, EBLOCKER_IP4, 53));
        // TCP from strict devices enters the Tor path, never direct.
        assertEquals(Action.redirectTo(EBLOCKER_IP4, torPort),
                natProbe.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
        assertEquals(Action.redirectTo(EBLOCKER_IP4, torPort),
                natProbe.tcpPacket(STRICT_SSL_IP4, EXTERNAL_IP4, 443));
        // Per-device scoping: non-strict devices and unknown/spoofed sources get no probe-ingress NAT.
        assertEquals(Action.returnFromChain(), natProbe.tcpPacket(NON_STRICT_TOR_IP4, EXTERNAL_IP4, 443));
        assertEquals(Action.returnFromChain(), natProbe.udpPacket(NON_STRICT_TOR_IP4, EBLOCKER_IP4, 53));
        assertEquals(Action.returnFromChain(), natProbe.tcpPacket(OTHER_IP4, EXTERNAL_IP4, 443));
        assertEquals(Action.returnFromChain(), natProbe.udpPacket("192.168.1.222", EXTERNAL_IP4, 53));
        assertEquals(Action.returnFromChain(), natProbe.tcpPacket("192.168.1.222", EXTERNAL_IP4, 443));

        // LAN interface behavior is unchanged (strict and non-strict Tor devices still use LAN rules).
        natProbe.setInput(standardInterface);
        assertEquals(Action.redirectTo(EBLOCKER_IP4, localDnsPort),
                natProbe.udpPacket(STRICT_IP4, EXTERNAL_IP4, 53));
        assertEquals(Action.redirectTo(EBLOCKER_IP4, torPort),
                natProbe.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
        assertEquals(Action.redirectTo(EBLOCKER_IP4, torPort),
                natProbe.tcpPacket(NON_STRICT_TOR_IP4, EXTERNAL_IP4, 443));

        Simulator inputProbe = new Simulator(filter.chain("INPUT"));
        inputProbe.setInput(probeIf);
        assertEquals(Action.accept(), inputProbe.udpPacket(STRICT_IP4, EBLOCKER_IP4, localDnsPort));
        assertEquals(Action.accept(), inputProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, localDnsPort));
        assertEquals(Action.accept(), inputProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, torPort));
        assertEquals(Action.accept(), inputProbe.tcpPacket(STRICT_SSL_IP4, EBLOCKER_IP4, torPort));
        // Probe ingress cannot reach admin/proxy/other local services.
        assertEquals(Action.drop(), inputProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 443));
        assertEquals(Action.drop(), inputProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, httpsPort));
        assertEquals(Action.drop(), inputProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, proxyPort));
        assertEquals(Action.drop(), inputProbe.udpPacket(STRICT_IP4, EBLOCKER_IP4, 1234));
        assertEquals(Action.drop(), inputProbe.udpPacket(NON_STRICT_TOR_IP4, EBLOCKER_IP4, localDnsPort));
        assertEquals(Action.drop(), inputProbe.tcpPacket(NON_STRICT_TOR_IP4, EBLOCKER_IP4, torPort));
        assertEquals(Action.drop(), inputProbe.tcpPacket("192.168.1.222", EBLOCKER_IP4, torPort));

        Simulator forwardProbe = new Simulator(filter.chain("FORWARD"));
        forwardProbe.setInput(probeIf);
        assertEquals(Action.reject(), forwardProbe.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443),
                "no direct forwarded leak from probe ingress in ACTIVE");
        assertEquals(Action.reject(), forwardProbe.udpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
        assertEquals(Action.reject(), forwardProbe.tcpPacket(NON_STRICT_TOR_IP4, EXTERNAL_IP4, 443));
        assertEquals(Action.reject(), forwardProbe.tcpPacket("192.168.1.222", EXTERNAL_IP4, 443));

        List<String> natRules = nat.chain("PREROUTING").getRulesAsStrings();
        assertTrue(natRules.contains("-i " + probeIf + " -s " + STRICT_IP4
                + " -d " + EBLOCKER_IP4 + " -p udp -m udp --dport 53 -j DNAT --to-destination "
                + EBLOCKER_IP4 + ":" + localDnsPort), natRules.toString());
        assertTrue(natRules.contains("-i " + probeIf + " -s " + STRICT_IP4
                + " -p tcp -j DNAT --to-destination "
                + EBLOCKER_IP4 + ":" + torPort), natRules.toString());
        assertFalse(natRules.stream().anyMatch(r -> r.contains("-i " + probeIf)
                && r.contains(NON_STRICT_TOR_IP4)), natRules.toString());
        assertFalse(natRules.stream().anyMatch(r -> r.contains("-i " + probeIf)
                && r.contains("ACCEPT")), natRules.toString());
    }

    @Test
    void ipv4ProbeIngressStrictActiveUsesTorAndOutageBlocksTcp() {
        String probeIf = TableGeneratorBase.TOR_PROBE_INTERFACE;
        for (TorPathState state : List.of(TorPathState.ACTIVE, TorPathState.OUTAGE, TorPathState.UNKNOWN)) {
            generatorIp4.setTorStrictState(snapshot(state));
            Table mangle = generatorIp4.generateMangleTable(filterIp4, Set.of());
            Table nat = generatorIp4.generateNatTable(filterIp4, Set.of());
            Table filter = generatorIp4.generateFilterTable(filterIp4, Set.of());

            Simulator mangleProbe = new Simulator(mangle.chain("PREROUTING"));
            mangleProbe.addSubChain(mangle.chain("TOR-STRICT"));
            mangleProbe.addSubChain(mangle.chain("vpn-router"));
            mangleProbe.setInput(probeIf);
            Simulator natProbe = new Simulator(nat.chain("PREROUTING"));
            natProbe.setInput(probeIf);
            Simulator inputProbe = new Simulator(filter.chain("INPUT"));
            inputProbe.setInput(probeIf);

            if (state == TorPathState.ACTIVE) {
                // Active: source IP returns from TOR-STRICT (only QUIC dropped), then NAT redirects to Tor.
                assertEquals(Action.returnFromChain(), mangleProbe.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
                assertEquals(Action.redirectTo(EBLOCKER_IP4, torPort),
                        natProbe.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
                assertEquals(Action.redirectTo(EBLOCKER_IP4, httpsPort),
                        natProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 443));
                assertEquals(Action.accept(), inputProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, torPort));
                assertEquals(Action.drop(), inputProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, httpsPort),
                        "probe ingress cannot reach local admin");
                assertEquals(Action.drop(), mangleProbe.udpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
            } else {
                // Outage/unknown: TOR-STRICT drops all strict-device traffic except DNS to eBlocker.
                assertEquals(Action.drop(), mangleProbe.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
                assertEquals(Action.drop(), mangleProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 443));
                assertEquals(Action.drop(), mangleProbe.udpPacket(STRICT_IP4, EXTERNAL_IP4, 53));
                assertEquals(Action.returnFromChain(), mangleProbe.udpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
                assertEquals(Action.returnFromChain(), mangleProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
            }
            // DNS to eBlocker reaches CoreDNS through the real redirect + input allow in every state.
            assertEquals(Action.returnFromChain(), mangleProbe.udpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
            assertEquals(Action.redirectTo(EBLOCKER_IP4, localDnsPort),
                    natProbe.udpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
            assertEquals(Action.accept(), inputProbe.udpPacket(STRICT_IP4, EBLOCKER_IP4, localDnsPort));
            assertEquals(Action.returnFromChain(), mangleProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
            assertEquals(Action.redirectTo(EBLOCKER_IP4, localDnsPort),
                    natProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
            assertEquals(Action.accept(), inputProbe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, localDnsPort));
        }
    }

    @Test
    void ipv6ProbeIngressRedirectsOnlyStrictDnsAndIsFailClosed() {
        generatorIp6.setTorStrictState(snapshot(TorPathState.ACTIVE));
        Table nat = generatorIp6.generateNatTable(filterIp6, Set.of());
        Table filter = generatorIp6.generateFilterTable(filterIp6, Set.of());
        Table mangle = generatorIp6.generateMangleTable(filterIp6, Set.of());
        String probeIf = TableGeneratorBase.TOR_PROBE_INTERFACE;

        Simulator natProbe = new Simulator(nat.chain("PREROUTING"));
        natProbe.setInput(probeIf);
        assertEquals(Action.redirectTo(localDnsPort), natProbe.udpPacket(STRICT_IP6, EBLOCKER_IP6, 53));
        assertEquals(Action.redirectTo(localDnsPort), natProbe.tcpPacket(STRICT_IP6, EBLOCKER_IP6, 53));
        assertEquals(Action.redirectTo(localDnsPort), natProbe.udpPacket(STRICT_LOCAL_IP6, EBLOCKER_IP6, 53));
        assertEquals(Action.returnFromChain(), natProbe.udpPacket("2a00:1111::99", EBLOCKER_IP6, 53));
        assertEquals(Action.returnFromChain(), natProbe.tcpPacket("2a00:1111::99", EXTERNAL_IP6, 443));
        List<String> natRules = nat.chain("PREROUTING").getRulesAsStrings();
        assertTrue(natRules.contains("-i " + probeIf + " -s " + STRICT_IP6
                + " -p udp -m udp --dport 53 -j REDIRECT --to-ports " + localDnsPort), natRules.toString());
        assertFalse(natRules.stream().anyMatch(r -> r.contains("-i " + probeIf) && r.contains("ACCEPT")));

        Simulator inputProbe = new Simulator(filter.chain("INPUT"));
        inputProbe.setInput(probeIf);
        assertEquals(Action.accept(), inputProbe.udpPacket(STRICT_IP6, EBLOCKER_IP6, localDnsPort));
        assertEquals(Action.accept(), inputProbe.tcpPacket(STRICT_IP6, EBLOCKER_IP6, localDnsPort));
        assertEquals(Action.drop(), inputProbe.tcpPacket(STRICT_IP6, EBLOCKER_IP6, torPort));
        assertEquals(Action.drop(), inputProbe.tcpPacket(STRICT_IP6, EBLOCKER_IP6, 443));
        assertEquals(Action.drop(), inputProbe.udpPacket("2a00:1111::99", EBLOCKER_IP6, localDnsPort));

        Simulator forwardProbe = new Simulator(filter.chain("FORWARD"));
        forwardProbe.setInput(probeIf);
        assertEquals(Action.reject(), forwardProbe.tcpPacket(STRICT_IP6, EXTERNAL_IP6, 443));
        assertEquals(Action.reject(), forwardProbe.tcpPacket("2a00:1111::99", EXTERNAL_IP6, 443));

        Simulator mangleProbe = new Simulator(mangle.chain("PREROUTING"));
        mangleProbe.addSubChain(mangle.chain("TOR-STRICT"));
        mangleProbe.addSubChain(mangle.chain("vpn-router"));
        mangleProbe.setInput(probeIf);
        assertEquals(Action.returnFromChain(), mangleProbe.udpPacket(STRICT_IP6, EBLOCKER_IP6, 53));
        assertEquals(Action.drop(), mangleProbe.tcpPacket(STRICT_IP6, EXTERNAL_IP6, 443));
        assertEquals(Action.drop(), mangleProbe.tcpPacket(STRICT_IP6, EBLOCKER_IP6, 443));
    }

    @Test
    void probeIngressIsFailClosedWithoutStrictDevices() {
        String probeIf = TableGeneratorBase.TOR_PROBE_INTERFACE;
        generatorIp4.setTorStrictState(TorStrictFirewallSnapshot.empty());
        Table nat4 = generatorIp4.generateNatTable(filterIp4, Set.of());
        Table filter4 = generatorIp4.generateFilterTable(filterIp4, Set.of());
        Simulator nat4Probe = new Simulator(nat4.chain("PREROUTING"));
        nat4Probe.setInput(probeIf);
        assertEquals(Action.returnFromChain(), nat4Probe.udpPacket(STRICT_IP4, EBLOCKER_IP4, 53));
        assertEquals(Action.returnFromChain(), nat4Probe.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443));
        Simulator input4Probe = new Simulator(filter4.chain("INPUT"));
        input4Probe.setInput(probeIf);
        assertEquals(Action.drop(), input4Probe.udpPacket(STRICT_IP4, EBLOCKER_IP4, localDnsPort));
        assertEquals(Action.drop(), input4Probe.tcpPacket(STRICT_IP4, EBLOCKER_IP4, torPort));
        Simulator forward4Probe = new Simulator(filter4.chain("FORWARD"));
        forward4Probe.setInput(probeIf);
        assertEquals(Action.reject(), forward4Probe.tcpPacket(STRICT_IP4, EXTERNAL_IP4, 443));

        generatorIp6.setTorStrictState(TorStrictFirewallSnapshot.empty());
        Table nat6 = generatorIp6.generateNatTable(filterIp6, Set.of());
        Table filter6 = generatorIp6.generateFilterTable(filterIp6, Set.of());
        Simulator nat6Probe = new Simulator(nat6.chain("PREROUTING"));
        nat6Probe.setInput(probeIf);
        assertEquals(Action.returnFromChain(), nat6Probe.udpPacket(STRICT_IP6, EBLOCKER_IP6, 53));
        Simulator input6Probe = new Simulator(filter6.chain("INPUT"));
        input6Probe.setInput(probeIf);
        assertEquals(Action.drop(), input6Probe.udpPacket(STRICT_IP6, EBLOCKER_IP6, localDnsPort));
        Simulator forward6Probe = new Simulator(filter6.chain("FORWARD"));
        forward6Probe.setInput(probeIf);
        assertEquals(Action.reject(), forward6Probe.tcpPacket(STRICT_IP6, EXTERNAL_IP6, 443));
    }

    @Test
    void noStrictDevicesProducesNoChainOrJump() {
        generatorIp4.setTorStrictState(TorStrictFirewallSnapshot.empty());
        Table mangle4 = generatorIp4.generateMangleTable(filterIp4, Set.of());
        assertFalse(mangle4.getChains().stream().anyMatch(c -> "TOR-STRICT".equals(c.getName())));
        assertFalse(mangle4.chain("PREROUTING").getRulesAsStrings().stream().anyMatch(r -> r.contains("TOR-STRICT")));

        generatorIp6.setTorStrictState(TorStrictFirewallSnapshot.empty());
        Table mangle6 = generatorIp6.generateMangleTable(filterIp6, Set.of());
        assertFalse(mangle6.getChains().stream().anyMatch(c -> "TOR-STRICT".equals(c.getName())));
        assertFalse(mangle6.chain("PREROUTING").getRulesAsStrings().stream().anyMatch(r -> r.contains("TOR-STRICT")));
    }
}
