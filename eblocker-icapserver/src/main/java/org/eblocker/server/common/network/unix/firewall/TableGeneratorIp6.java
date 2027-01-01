/*
 * Copyright 2022 eBlocker Open Source UG (haftungsbeschraenkt)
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

import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.Ipv6Cidr;
import org.eblocker.server.common.data.wireguard.WireGuardIpv6Addressing;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.common.util.Ip6Utils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

public class TableGeneratorIp6 extends TableGeneratorBase {
    private static final Logger LOG = LoggerFactory.getLogger(TableGeneratorIp6.class);

    final static Ip6Address publicNetwork = Ip6Address.parse("2000::");
    final static int publicNetworkPrefixLength = 3;

    // Must stay aligned with wireguard-server-control.
    private static final String WIREGUARD_INTERFACE = "wg0";
    private static final int WIREGUARD_SERVER_PORT = 51820;
    private static final String WIREGUARD_WAN_PREFIX = "2000::/3";
    private static final String WIREGUARD_ULA_PREFIX = "fc00::/7";
    private static final String WIREGUARD_LINK_LOCAL_PREFIX = "fe80::/10";
    private static final String WIREGUARD_PROVIDER_INTERFACE = "wg1";

    private Set<String> prefixes = Set.of();
    private final String malwareIp6SetName;
    private final int proxyHTTPSMacPort;

    private boolean wireGuardServerEnabled;
    private String wireGuardUlaPrefix;
    private String wireGuardServerAddress;
    private final Set<String> wireGuardPeerAddresses = new TreeSet<>();
    private final Set<String> wireGuardLanAccessAddresses = new TreeSet<>();
    private final Rule wireGuardInput = new Rule().input(WIREGUARD_INTERFACE);
    private WireGuardProviderRuntimeState wireGuardProviderState;

    @Inject
    public TableGeneratorIp6(@Named("network.interface.name") String standardInterface,
                             @Named("network.vpn.interface.name") String mobileVpnInterface,
                             @Named("httpPort") int httpPort,
                             @Named("httpsPort") int httpsPort,
                             @Named("proxyPort") int proxyPort,
                             @Named("proxyHTTPSPort") int proxyHTTPSPort,
                             @Named("quic.proxy.port") int quicProxyPort,
                             @Named("proxyHTTPSMacPort") int proxyHTTPSMacPort,
                             @Named("dns.server.port") int localDnsPort,
                             @Named("malware.filter.ip6set.name") String malwareIp6SetName,
                             @Named("tor.port") int torPort,
                             @Named("tor.dns.port") int torDnsPort,
                             @Named("tor.mark") int torMark
                             ) {
        super(standardInterface, mobileVpnInterface, httpPort, httpsPort, proxyPort, proxyHTTPSPort, quicProxyPort, localDnsPort, torPort, torDnsPort, torMark);
        this.malwareIp6SetName = malwareIp6SetName;
        this.proxyHTTPSMacPort = proxyHTTPSMacPort;
    }

    @Override
    public Table generateNatTable(IpAddressFilter ipAddressFilter, Set<OpenVpnClientState> anonVpnClients) {
        Table natTable = new Table("nat");
        Chain preRouting = natTable.chain("PREROUTING").accept();
        natTable.chain("INPUT").accept();
        Chain output = natTable.chain("OUTPUT").accept();
        Chain postRouting = natTable.chain("POSTROUTING").accept();
        Chain localRedirects = natTable.chain("local-redirects");
        Chain outputMasquerading = natTable.chain("masquerading");

        // WireGuard Full tunnel peers (Phase 2b): DNS DNAT to CoreDNS and
        // NAT66 on the uplink independent of masqueradeEnabled. wg0 never
        // enters the eth0 local-redirects/Squid/Tor chains.
        if (wireGuardServerEnabled && wireGuardUlaPrefix != null && wireGuardServerAddress != null) {
            preRouting
                    .rule(new Rule(wireGuardInput).dns().destinationIp(wireGuardServerAddress)
                            .redirectTo(wireGuardServerAddress, localDnsPort))
                    .rule(new Rule(wireGuardInput).dnsTcp().destinationIp(wireGuardServerAddress)
                            .redirectTo(wireGuardServerAddress, localDnsPort));
            if (dnsEnabled) {
                preRouting
                        .rule(new Rule(wireGuardInput).dns()
                                .redirectTo(wireGuardServerAddress, localDnsPort))
                        .rule(new Rule(wireGuardInput).dnsTcp()
                                .redirectTo(wireGuardServerAddress, localDnsPort));
            }
            postRouting.rule(new Rule(standardOutput)
                    .sourceIp(wireGuardUlaPrefix)
                    .masquerade());
        }

        // Outgoing WireGuard provider: NAT66 selected device traffic to the
        // tunnel address and accept locally generated tunnel-bound traffic.
        if (providerMarksActive()) {
            Rule outputProviderInterface = new Rule().output(WIREGUARD_PROVIDER_INTERFACE);
            postRouting.rule(new Rule(outputProviderInterface).masquerade());
            output.rule(new Rule(outputProviderInterface).accept());
        }

        if (ownIpAddress == null) {
            LOG.warn("IPv6 link-local address not (yet) available. Unable to set up NAT table.");
            return natTable;
        }
        // always answer dns queries directed at eblocker (UDP and TCP)
        preRouting
                .rule(new Rule(standardInput).dns().destinationIp(ownIpAddress).redirectTo(ownIpAddress, localDnsPort))
                .rule(new Rule(standardInput).dnsTcp().destinationIp(ownIpAddress).redirectTo(ownIpAddress, localDnsPort));

        // Device-bound Tor probe DNS enters on the root-helper veth ebtorp0
        // without a LAN MAC: redirect only known strict-device IPv6 sources
        // to CoreDNS (probe target is eBlocker's global IPv6, while ownIpAddress
        // here is link-local, so use port REDIRECT like LAN DNS). No interface-
        // wide redirect.
        if (torProbeIngressActive()) {
            for (String ip : torStrictState.getIp6Addresses()) {
                preRouting
                        .rule(new Rule(probeInput).sourceIp(ip).dns().redirectTo(localDnsPort))
                        .rule(new Rule(probeInput).sourceIp(ip).dnsTcp().redirectTo(localDnsPort));
            }
        }

        // Redirect port 80 & 443 to icapserver backend for user friendly URLs if not running in server mode
        if (serverEnvironment) {
            preRouting.rule(new Rule(standardInput).http().destinationIp(ownIpAddress).returnFromChain());
        } else {
            preRouting
                    .rule(new Rule().http().destinationIp(ownIpAddress).redirectTo(ownIpAddress, httpPort))
                    .rule(new Rule().https().destinationIp(ownIpAddress).redirectTo(ownIpAddress, httpsPort));
        }

        ipAddressFilter.getDisabledDevicesIps()
                .forEach(ip -> preRouting.rule(autoInputForSource(ip).returnFromChain()));
        ipAddressFilter.getDisabledDevicesMacs().forEach(mac -> preRouting
                .rule(new Rule(standardInput).macSource(mac).returnFromChain()));

        prefixes.forEach(prefix -> {
            preRouting.rule(new Rule(standardInput).sourceIp(prefix).jumpToChain(localRedirects.getName()));
        });
        preRouting.rule(new Rule(standardInput).sourceIp("fc00::/7").jumpToChain(localRedirects.getName()));

        ipAddressFilter.getDisabledDevicesIps().stream()
                .filter(this::isPublicOrUniqueLocalIp)
                .forEach(ip -> localRedirects
                        .rule(autoInputForSource(ip).returnFromChain()));
        ipAddressFilter.getDisabledDevicesMacs().forEach(mac -> localRedirects
                .rule(new Rule(standardInput).macSource(mac).returnFromChain()));

        if (dnsEnabled) {
            // Redirect external DNS only for enabled devices (prevents untracked temporary IPv6 privacy addresses on disabled devices from hitting eblocker-dns;
            // explicit DNS queries directly to ownIpAddress are still handled above):
            // MAC-based rules come first so untracked IPv6 temporary addresses are covered immediately;
            // IP-based rules remain as fallback for interfaces without a usable Ethernet MAC (mobile/VPN).
            ipAddressFilter.getEnabledDevicesMacs()
                    .forEach(mac -> preRouting.rule(new Rule(standardInput).macSource(mac).dns().redirectTo(localDnsPort)));
            ipAddressFilter.getEnabledDevicesMacs()
                    .forEach(mac -> preRouting.rule(new Rule(standardInput).macSource(mac).dnsTcp().redirectTo(localDnsPort)));
            ipAddressFilter.getEnabledDevicesIps().stream()
                    .filter(ip -> !isMobileClient(ip) || mobileVpnServerActive())
                    .forEach(ip -> preRouting.rule(autoInputForSource(ip).dns().redirectTo(localDnsPort)));
            ipAddressFilter.getEnabledDevicesIps().stream()
                    .filter(ip -> !isMobileClient(ip) || mobileVpnServerActive())
                    .forEach(ip -> preRouting.rule(autoInputForSource(ip).dnsTcp().redirectTo(localDnsPort)));
        }

        List<String> sslEnabledDevices = sslEnabled
                ? ipAddressFilter.getSslEnabledDevicesIps().stream()
                        .filter(ip -> !isMobileClient(ip) || mobileVpnServerActive())
                        .filter(this::isPublicOrUniqueLocalIp)
                        .toList()
                : List.of();
        List<String> sslEnabledDeviceMacs = sslEnabled
                ? ipAddressFilter.getSslEnabledDevicesMacs()
                : List.of();
        boolean sslRedirectActive = !sslEnabledDevices.isEmpty() || !sslEnabledDeviceMacs.isEmpty();

        // MAC-based redirects come before IP-based rules. LAN devices are matched by their
        // stable Ethernet MAC (including not yet learned IPv6 privacy/temporary addresses);
        // IP rules remain as fallback for mobile/VPN/legacy paths without a usable MAC.
        ipAddressFilter.getEnabledDevicesMacs().forEach(mac ->
                localRedirects.rule(new Rule(standardInput).macSource(mac).http().redirectTo(selectTargetIp(), proxyPort)));

        // Provider-selected devices must not use the local QUIC proxy (its
        // upstream sockets are unmarked and bypass tunnel/guard/IPv6-block
        // routing). Skip the HTTP/3 redirect for them (MAC + IP) and reject
        // UDP/443 in FORWARD below so clients fall back to TCP/Squid.
        if (providerQuicBlockActive()) {
            for (String mac : providerQuicBlockedMacs(ipAddressFilter)) {
                localRedirects.rule(new Rule(standardInput).macSource(mac).http3().returnFromChain());
            }
            for (String ip : providerQuicBlockedIps(ipAddressFilter, anonVpnClients)) {
                localRedirects.rule(autoInputForSource(ip).http3().returnFromChain());
            }
        }
        if (sslEnabled) {
            // MAC-intercepted SSL traffic goes to the dedicated Squid port that bumps without
            // requiring the (not yet learned) IPv6 temporary address in sslclients.
            sslEnabledDeviceMacs.forEach(mac ->
                    localRedirects.rule(new Rule(standardInput).macSource(mac).https().redirectTo(selectTargetIp(), proxyHTTPSMacPort)));
        }
        if (malwareSetEnabled) {
            ipAddressFilter.getMalwareDevicesMacs().forEach(mac ->
                    localRedirects.rule(new Rule(standardInput)
                            .macSource(mac)
                            .tcp()
                            .matchSet(true, malwareIp6SetName, "dst", "dst")
                            .redirectTo(selectTargetIp(), proxyPort)));
        }
        if (sslEnabled && sslRedirectActive) {
            // Preserve Tor priority: Tor does not carry UDP/443, so leave it to the FORWARD reject rule
            ipAddressFilter.getTorDevicesMacs().forEach(mac ->
                    localRedirects.rule(new Rule(standardInput).macSource(mac).http3().returnFromChain()));

            // Redirect HTTP/3 (UDP/443) of SSL-enabled MACs to the local QUIC proxy
            sslEnabledDeviceMacs.forEach(mac ->
                    localRedirects.rule(new Rule(standardInput).macSource(mac).http3().redirectTo(selectTargetIp(), quicProxyPort)));
        }

        // Redirect port 80 to the proxy only for enabled devices (prevents untracked temporary IPv6 privacy addresses on disabled devices from hitting Squid):
        ipAddressFilter.getEnabledDevicesIps().stream()
                .filter(ip -> !isMobileClient(ip) || mobileVpnServerActive())
                .filter(this::isPublicOrUniqueLocalIp)
                .forEach(ip -> localRedirects.rule(autoInputForSource(ip).http().redirectTo(selectTargetIp(ip), proxyPort)));

        if (sslEnabled) {
            //Redirect only devices, which are enabled and SSL is enabled
            sslEnabledDevices.forEach(ip ->
                    localRedirects.rule(autoInputForSource(ip).https().redirectTo(selectTargetIp(ip), proxyHTTPSPort)));

            if (sslRedirectActive) {
                // Preserve Tor priority: Tor does not carry UDP/443, so leave it to the FORWARD reject rule
                ipAddressFilter.getTorDevicesIps().forEach(ip ->
                        localRedirects.rule(autoInputForSource(ip).http3().returnFromChain()));

                //Redirect HTTP/3 (UDP/443) of SSL-enabled devices to the local QUIC proxy
                sslEnabledDevices.forEach(ip ->
                        localRedirects.rule(autoInputForSource(ip).http3().redirectTo(selectTargetIp(ip), quicProxyPort)));
            }
        }

        // Redirect any ip / non-standard-ports known to host malware to squid for filtering
        if (malwareSetEnabled) {
            ipAddressFilter.getMalwareDevicesIps().stream()
                    .filter(ip -> !isMobileClient(ip) || mobileVpnServerActive())
                    .filter(this::isPublicOrUniqueLocalIp)
                    .forEach(ip ->
                            localRedirects.rule(autoInputForSource(ip)
                                    .tcp()
                                    .matchSet(true, malwareIp6SetName, "dst", "dst")
                                    .redirectTo(selectTargetIp(ip), proxyPort)));
        }

        // Redirect all traffic from tor-clients (MAC first, then IP fallback)
        ipAddressFilter.getTorDevicesMacs()
                .forEach(mac -> {
                    if (!dnsEnabled) {
                        // Tor's DNSPort is UDP-only; TCP/53 from Tor clients continues to use the Tor TransPort redirect below.
                        preRouting.rule(new Rule(standardInput).macSource(mac).dns().redirectTo(selectTargetIp(), torDnsPort));
                    }
                    preRouting.rule(new Rule(standardInput).macSource(mac).tcp().redirectTo(selectTargetIp(), torPort));
                });
        ipAddressFilter.getTorDevicesIps()
                .forEach(ip -> {
                    if (!dnsEnabled) {
                        // Tor's DNSPort is UDP-only; TCP/53 from Tor clients continues to use the Tor TransPort redirect below.
                        preRouting.rule(autoInputForSource(ip).dns().redirectTo(selectTargetIp(ip), torDnsPort));
                    }
                    preRouting.rule(autoInputForSource(ip).tcp().redirectTo(selectTargetIp(ip), torPort));
                });

        // Send traffic from Squid marked with 0x100 to Tor
        output.rule(new Rule(standardOutput).matchMark(torMark).tcp().redirectTo(ownIpAddress, torPort));

        for (OpenVpnClientState client : anonVpnClients) {
            if (client.getState() == OpenVpnClientState.State.ACTIVE) {
                if (client.getVirtualInterfaceName() == null) {
                    throw new EblockerException("Error while trying to create firewall rules for VPN profile (" + client.getId() + ") , no name of virtual interface set!");
                }
                Rule outputVirtualInterface = new Rule().output(client.getVirtualInterfaceName());
                postRouting.rule(new Rule(outputVirtualInterface).masquerade());
                output.rule(new Rule(outputVirtualInterface).accept());
            }
        }

        // Masquerading is used only for enabled devices (prevents untracked temporary IPv6 privacy addresses on disabled devices from being masqueraded)
        postRouting.rule(new Rule(standardOutput).jumpToChain(outputMasquerading.getName()));
        ipAddressFilter.getEnabledDevicesIps().stream()
                .filter(this::isPublicOrUniqueLocalIp)
                .forEach(ip -> outputMasquerading.rule(new Rule().sourceIp(ip).masquerade()));

        return natTable;
    }

    @Override
    public Table generateFilterTable(IpAddressFilter ipAddressFilter, Set<OpenVpnClientState> anonVpnClients) {
        Table filterTable = new Table("filter");

        Chain forward = filterTable.chain("FORWARD").accept();
        Chain input = filterTable.chain("INPUT").accept();
        Chain output = filterTable.chain("OUTPUT").accept();
        output.rule(new Rule().icmpv6().icmpType(Rule.Icmp6Type.REDIRECT).drop());

        // Reject client DNS-over-TLS/DoQ on port 853 to prevent bypassing the eBlocker DNS firewall.
        // Only forwarded and input traffic from clients is filtered; eBlocker's own outgoing DoT/DoH
        // traffic (OUTPUT, e.g. Secure DNS upstreams) remains allowed.
        forward
                .rule(new Rule().dot().rejectWithTcpReset())
                .rule(new Rule().doq().reject());
        input
                .rule(new Rule().dot().rejectWithTcpReset())
                .rule(new Rule().doq().reject());

        // Probe ingress (root-helper veth) is fail-closed: only redirected
        // DNS to CoreDNS for known strict-device IPv6 sources may reach local
        // services (strict IPv6 has no Tor path and other traffic is dropped
        // in TOR-STRICT/filter); all other input is dropped and all
        // forwarding rejected so ebtorp0 cannot bypass the firewall.
        if (torProbeIngressActive()) {
            for (String ip : torStrictState.getIp6Addresses()) {
                input
                        .rule(new Rule(probeInput).sourceIp(ip).udp().destinationPort(localDnsPort).accept())
                        .rule(new Rule(probeInput).sourceIp(ip).tcp().destinationPort(localDnsPort).accept());
            }
        }
        input.rule(new Rule(probeInput).drop());
        forward.rule(new Rule(probeInput).reject());

        // Provider kill-switch guard and IPv6 fail-closed public block are
        // inserted after the DoT/DoQ rejects so DNS bypass attempts stay
        // rejected while selected devices never leak via WAN.
        if (providerGuardActive()) {
            addProviderGuardRules(filterTable, forward, ipAddressFilter, anonVpnClients);
            addProviderGuardOutputRules(output);
        }
        if (providerIpv6BlockedActive()) {
            addProviderIpv6BlockRules(ipAddressFilter, anonVpnClients, input, forward);
            addProviderIpv6BlockOutputRules(output);
        }
        if (providerQuicBlockActive()) {
            addProviderQuicBlockRules(forward, ipAddressFilter, anonVpnClients);
        }

        // WireGuard is UDP only: allow UDP/51820 on the uplink while the
        // server is active and keep TCP/51820 closed.
        if (wireGuardServerEnabled) {
            input.rule(new Rule(standardInput).tcp()
                    .destinationPort(WIREGUARD_SERVER_PORT)
                    .rejectWithTcpReset());
            input.rule(new Rule(standardInput).udp()
                    .destinationPort(WIREGUARD_SERVER_PORT)
                    .accept());
        }

        // WireGuard peer forwarding whitelist after the DoT/DoQ rejects:
        // global unicast for every authorized peer, ULA/link-local only with
        // allowLanAccess, then reject all remaining wg0 forwarding.
        if (wireGuardServerEnabled) {
            for (String peerAddress : wireGuardPeerAddresses) {
                forward.rule(new Rule(wireGuardInput)
                        .sourceIp(peerAddress)
                        .output(standardInterface)
                        .destinationIp(WIREGUARD_WAN_PREFIX)
                        .accept());
            }
            for (String peerAddress : wireGuardLanAccessAddresses) {
                forward.rule(new Rule(wireGuardInput)
                        .sourceIp(peerAddress)
                        .destinationIp(WIREGUARD_ULA_PREFIX)
                        .accept());
                forward.rule(new Rule(wireGuardInput)
                        .sourceIp(peerAddress)
                        .destinationIp(WIREGUARD_LINK_LOCAL_PREFIX)
                        .accept());
            }
            forward.rule(new Rule(wireGuardInput).reject());
        }

        // Drop all traffic which has not been diverted to tor here (MAC first, then IP fallback)
        ipAddressFilter.getTorDevicesMacs()
                .forEach(mac -> forward.rule(new Rule(standardInput).macSource(mac).reject()));
        ipAddressFilter.getTorDevicesIps()
                .forEach(ip -> forward.rule(new Rule(standardInput).sourceIp(ip).reject()));

        // HTTP/3 for SSL-enabled devices (MAC and IP) is redirected to the local QUIC proxy via NAT.
        // No HTTP/3-specific FORWARD reject is generated; the Tor reject rules above still apply.

        // The dedicated MAC-bump Squid port is only meant for sslEnabled LAN device MACs
        // redirected by the MAC NAT rules above. Reject direct connections from other LAN MACs.
        if (sslEnabled) {
            ipAddressFilter.getSslEnabledDevicesMacs().forEach(mac ->
                    input.rule(new Rule(standardInput).macSource(mac).tcp().destinationPort(proxyHTTPSMacPort).accept()));
            input.rule(new Rule().tcp().destinationPort(proxyHTTPSMacPort).rejectWithTcpReset());
        }

        // block IPv6 for VPN provider that do not support it
        for (OpenVpnClientState client : anonVpnClients) {
            if (client.getState() == OpenVpnClientState.State.ACTIVE) {
                List<String> clientIps = ipAddressFilter.getDevicesIps(client.getDevices());
                if (client.getGatewayIp6() == null) {
                    clientIps.forEach(ip -> blockFromPublicIp(ip, input, forward));
                }
            }
        }

        return filterTable;
    }

    private boolean isPublicOrUniqueLocalIp(String ip) {
        Ip6Address address = Ip6Address.parse(ip);
        return Ip6Utils.isInNetwork(address, publicNetwork, publicNetworkPrefixLength) || Ip6Utils.isUniqueLocal(address);
    }

    private boolean isPublicIp(String ip) {
        return Ip6Utils.isInNetwork(Ip6Address.parse(ip), publicNetwork, publicNetworkPrefixLength);
    }

    private void blockFromPublicIp(String ip, Chain... chains) {
        if (isPublicIp(ip)) {
            Rule blockFromIpTcp = new Rule().sourceIp(ip).tcp().rejectWithTcpReset();
            Rule blockFromIpUdp = new Rule().sourceIp(ip).udp().reject();
            for (Chain chain : chains) {
                chain.rule(blockFromIpTcp);
                chain.rule(blockFromIpUdp);
            }
        }
    }

    @Override
    public Table generateMangleTable(IpAddressFilter ipAddressFilter, Set<OpenVpnClientState> anonVpnClients) {
        Table mangleTable = new Table("mangle");

        //create vpn-routing or decision chain
        Chain vpnRoutingChain = mangleTable.chain("vpn-router");
        Chain output = mangleTable.chain("OUTPUT");

        final Rule jumpToVpnChain = new Rule().jumpToChain(vpnRoutingChain.getName());
        output.rule(jumpToVpnChain);
        Chain preRouting = mangleTable.chain("PREROUTING");
        if (torStrictState != null && torStrictState.hasStrictDevices()) {
            Chain torStrict = mangleTable.chain("TOR-STRICT");
            preRouting.rule(new Rule().jumpToChain(torStrict.getName()));
            addTorStrictRules(torStrict);
        }
        preRouting.rule(jumpToVpnChain);

        if (providerMarksActive()) {
            Rule providerMark = new Rule().setMark(wireGuardProviderState.getRoute());
            // Keep on-link LAN/global/ULA prefixes, eBlocker's own address,
            // loopback, link-local and multicast local before marking both
            // selected device traffic and tunnel-address-sourced DNS traffic.
            addProviderLocalReturns(vpnRoutingChain, new Rule());
            if (!wireGuardProviderState.getEffectiveIpv6Cidrs().isEmpty()) {
                for (String ip : providerDeviceIps(ipAddressFilter, anonVpnClients)) {
                    vpnRoutingChain.rule(new Rule(providerMark).sourceIp(ip));
                }
            }
            addProviderLocalReturns(output, new Rule());
            for (String tunnelAddress : providerTunnelIpv6Addresses()) {
                output.rule(new Rule(providerMark).sourceIp(tunnelAddress));
            }
        }

        for (OpenVpnClientState client : anonVpnClients) {
            if (client.getState() == OpenVpnClientState.State.ACTIVE) {
                // mark VPN traffic
                List<String> clientIps = ipAddressFilter.getDevicesIps(client.getDevices());
                Rule markClientRoute = new Rule().setMark(client.getRoute());
                clientIps.forEach(ip -> vpnRoutingChain.rule(new Rule(markClientRoute).sourceIp(ip)));
            }
        }
        return mangleTable;
    }


    private void addTorStrictRules(Chain torStrict) {
        List<String> eblockerIps = new ArrayList<>(torStrictState.getEblockerIp6());
        if (eblockerIps.isEmpty() && ownIpAddress != null && !ownIpAddress.trim().isEmpty()) {
            eblockerIps.add(ownIpAddress);
        }
        Set<String> ndDestinations = new java.util.TreeSet<>();
        ndDestinations.add("fe80::/10");
        ndDestinations.add("ff02::/16");
        ndDestinations.addAll(eblockerIps);
        Rule.Icmp6Type[] ndTypes = new Rule.Icmp6Type[]{
                Rule.Icmp6Type.ROUTER_SOLICITATION,
                Rule.Icmp6Type.ROUTER_ADVERTISEMENT,
                Rule.Icmp6Type.NEIGHBOR_SOLICITATION,
                Rule.Icmp6Type.NEIGHBOR_ADVERTISEMENT
        };
        // DNS to eBlocker only for the device's KNOWN IPv6 addresses, matching
        // the IP-keyed StrictTorBlockedIps and resolver mapping in CoreDNS.
        // A not-yet-known/rotating IPv6 address cannot use IPv6 DNS (the MAC
        // drop below blocks it); IPv4 DNS remains available in ACTIVE.
        for (String ip : torStrictState.getIp6Addresses()) {
            for (String eblockerIp : eblockerIps) {
                torStrict.rule(new Rule().sourceIp(ip).dns().destinationIp(eblockerIp).returnFromChain());
                torStrict.rule(new Rule().sourceIp(ip).dnsTcp().destinationIp(eblockerIp).returnFromChain());
            }
        }
        // ND/RS/NA is allowed by strict MAC (covers rotating addresses) and
        // by known IPv6 addresses, but only to link-local, link-local
        // multicast (ff02::/16) or eBlocker destinations.
        for (String mac : torStrictState.getMacAddresses()) {
            for (String destination : ndDestinations) {
                for (Rule.Icmp6Type type : ndTypes) {
                    torStrict.rule(new Rule().destinationIp(destination).macSource(mac)
                            .icmpv6().icmpType(type).returnFromChain());
                }
            }
        }
        for (String ip : torStrictState.getIp6Addresses()) {
            for (String destination : ndDestinations) {
                for (Rule.Icmp6Type type : ndTypes) {
                    torStrict.rule(new Rule().sourceIp(ip).destinationIp(destination)
                            .icmpv6().icmpType(type).returnFromChain());
                }
            }
        }
        // Drop known IPv6 addresses first, then every other IPv6 packet from
        // a strict device MAC (fail-closed in all states).
        for (String ip : torStrictState.getIp6Addresses()) {
            torStrict.rule(new Rule().sourceIp(ip).drop());
        }
        for (String mac : torStrictState.getMacAddresses()) {
            torStrict.rule(new Rule().macSource(mac).drop());
        }
        torStrict.rule(new Rule().returnFromChain());
    }

    public void setPrefixes(Set<String> prefixes) {
        this.prefixes = prefixes;
    }

    public void setWireGuardServerEnabled(boolean wireGuardServerEnabled) {
        this.wireGuardServerEnabled = wireGuardServerEnabled;
    }

    public void setWireGuardProviderState(WireGuardProviderRuntimeState wireGuardProviderState) {
        this.wireGuardProviderState = wireGuardProviderState;
    }

    private boolean providerMarksActive() {
        return wireGuardProviderState != null
                && wireGuardProviderState.isMarksActive()
                && validProviderRoute(wireGuardProviderState.getRoute());
    }

    private boolean providerGuardActive() {
        return wireGuardProviderState != null
                && wireGuardProviderState.isGuardActive()
                && validProviderRoute(wireGuardProviderState.getRoute());
    }

    private boolean providerQuicBlockActive() {
        return providerMarksActive() || providerGuardActive() || providerIpv6BlockedActive();
    }

    private List<String> providerQuicBlockedIps(IpAddressFilter ipAddressFilter,
                                                Set<OpenVpnClientState> anonVpnClients) {
        Set<String> result = new LinkedHashSet<>(providerDeviceIps(ipAddressFilter, anonVpnClients));
        result.addAll(providerGuardDeviceIps(ipAddressFilter, anonVpnClients));
        return new ArrayList<>(result);
    }

    private List<String> providerQuicBlockedMacs(IpAddressFilter ipAddressFilter) {
        if (wireGuardProviderState == null) {
            return List.of();
        }
        Set<String> ids = new LinkedHashSet<>(wireGuardProviderState.getDeviceIds());
        ids.addAll(wireGuardProviderState.getGuardDeviceIds());
        if (ids.isEmpty()) {
            return List.of();
        }
        return ipAddressFilter.getDevicesMacs(ids);
    }

    private List<String> providerGuardDnsServers() {
        if (wireGuardProviderState == null) {
            return List.of();
        }
        List<String> source = wireGuardProviderState.getGuardDnsServerAddresses();
        if (source.isEmpty()) {
            source = wireGuardProviderState.getDnsServerAddresses();
        }
        List<String> result = new ArrayList<>();
        for (String raw : source) {
            if (raw == null) {
                continue;
            }
            String value = raw.trim();
            // IPv6 firewall rules must never contain IPv4 literals (invalid
            // ip6tables config). IPv4 DNS servers are handled by the IPv4
            // generator only.
            if (value.isEmpty() || value.indexOf(':') < 0) {
                continue;
            }
            try {
                result.add(Ipv6Cidr.parse(value + "/128").getNetworkAddress());
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed runtime entries; the service validates them.
            }
        }
        return result;
    }

    /**
     * Rejects provider-selected devices' external HTTP/3 while returning
     * local/on-link/LAN/ULA/link-local destinations (mirroring IPv4 LAN QUIC
     * acceptance) so LAN HTTP/3 stays reachable and external QUIC falls back
     * to TCP/Squid (marked/tunneled).
     */
    private void addProviderQuicBlockRules(Chain forward, IpAddressFilter ipAddressFilter,
                                           Set<OpenVpnClientState> anonVpnClients) {
        List<String> localDestinations = new ArrayList<>();
        localDestinations.add("::1");
        if (ownIpAddress != null) {
            localDestinations.add(ownIpAddress);
        }
        localDestinations.add("fe80::/10");
        localDestinations.add("fc00::/7");
        localDestinations.add("ff00::/8");
        for (String prefix : prefixes) {
            if (prefix != null && !prefix.trim().isEmpty()) {
                localDestinations.add(prefix.trim());
            }
        }
        for (String mac : providerQuicBlockedMacs(ipAddressFilter)) {
            Rule template = new Rule(standardInput).macSource(mac).http3();
            for (String destination : localDestinations) {
                forward.rule(new Rule(template).destinationIp(destination).returnFromChain());
            }
            forward.rule(new Rule(template).reject());
        }
        for (String ip : providerQuicBlockedIps(ipAddressFilter, anonVpnClients)) {
            Rule template = new Rule(standardInput).sourceIp(ip).http3();
            for (String destination : localDestinations) {
                forward.rule(new Rule(template).destinationIp(destination).returnFromChain());
            }
            forward.rule(new Rule(template).reject());
        }
    }

    private boolean providerIpv6BlockedActive() {
        return wireGuardProviderState != null
                && wireGuardProviderState.isIpv6Blocked()
                && validProviderRoute(wireGuardProviderState.getRoute());
    }

    private static boolean validProviderRoute(Integer route) {
        return route != null && route >= 1 && route <= 254;
    }

    private void addProviderGuardRules(Table table, Chain forward, IpAddressFilter ipAddressFilter,
                                       Set<OpenVpnClientState> anonVpnClients) {
        Chain guard = table.chain("provider-guard");
        forward.rule(new Rule().jumpToChain(guard.getName()));
        List<String> deviceIps = providerGuardDeviceIps(ipAddressFilter, anonVpnClients);
        boolean fullTunnel = providerGuardFullTunnel();
        List<String> cidrs = fullTunnel ? List.of() : providerGuardIpv6Cidrs();
        for (String ip : deviceIps) {
            addProviderLocalReturns(guard, new Rule().sourceIp(ip));
            if (fullTunnel) {
                guard.rule(new Rule().sourceIp(ip).drop());
            } else {
                for (String cidr : cidrs) {
                    guard.rule(new Rule().sourceIp(ip).destinationIp(cidr).drop());
                }
            }
        }
    }

    private void addProviderGuardOutputRules(Chain output) {
        if (wireGuardProviderState == null || !validProviderRoute(wireGuardProviderState.getRoute())) {
            return;
        }
        Rule marked = new Rule().matchMark(wireGuardProviderState.getRoute());
        addProviderLocalReturns(output, marked);
        // CoreDNS queries to profile DNS resolvers are routed by destination
        // policy rules (unmarked); fail them closed while the guard is active.
        for (String dnsServer : providerGuardDnsServers()) {
            output.rule(new Rule().destinationIp(dnsServer).dns().drop());
            output.rule(new Rule().destinationIp(dnsServer).dnsTcp().drop());
        }
        if (providerGuardFullTunnel()) {
            output.rule(new Rule(marked).drop());
        } else {
            for (String cidr : providerGuardIpv6Cidrs()) {
                output.rule(new Rule(marked).destinationIp(cidr).drop());
            }
        }
    }

    private void addProviderLocalReturns(Chain chain, Rule template) {
        chain.rule(new Rule(template).destinationIp("::1").returnFromChain());
        if (ownIpAddress != null) {
            chain.rule(new Rule(template).destinationIp(ownIpAddress).returnFromChain());
        }
        chain.rule(new Rule(template).destinationIp("fe80::/10").returnFromChain());
        chain.rule(new Rule(template).destinationIp("ff00::/8").returnFromChain());
        for (String prefix : prefixes) {
            if (prefix != null && !prefix.trim().isEmpty()) {
                chain.rule(new Rule(template).destinationIp(prefix.trim()).returnFromChain());
            }
        }
    }

    private void addProviderIpv6BlockOutputRules(Chain output) {
        if (wireGuardProviderState == null || !validProviderRoute(wireGuardProviderState.getRoute())) {
            return;
        }
        Rule marked = new Rule().matchMark(wireGuardProviderState.getRoute());
        addProviderLocalReturns(output, marked);
        output.rule(new Rule(marked).drop());
    }

    private void addProviderIpv6BlockRules(IpAddressFilter ipAddressFilter,
                                           Set<OpenVpnClientState> anonVpnClients,
                                           Chain input, Chain forward) {
        for (String ip : providerBlockedDeviceIps(ipAddressFilter, anonVpnClients)) {
            if (isPublicIp(ip)) {
                input.rule(new Rule().sourceIp(ip).drop());
                forward.rule(new Rule().sourceIp(ip).drop());
            }
        }
    }

    private boolean providerGuardFullTunnel() {
        if (wireGuardProviderState == null) {
            return false;
        }
        Boolean override = wireGuardProviderState.getGuardFullTunnel();
        if (override != null) {
            return override;
        }
        return "FULL_TUNNEL".equals(wireGuardProviderState.getRoutingMode());
    }

    private List<String> providerGuardDeviceIps(IpAddressFilter ipAddressFilter,
                                                Set<OpenVpnClientState> anonVpnClients) {
        if (wireGuardProviderState == null) {
            return List.of();
        }
        List<String> guardIds = wireGuardProviderState.getGuardDeviceIds();
        if (guardIds.isEmpty()) {
            return providerDeviceIps(ipAddressFilter, anonVpnClients);
        }
        return providerDeviceIpsForIds(ipAddressFilter, anonVpnClients, guardIds);
    }

    private List<String> providerDeviceIps(IpAddressFilter ipAddressFilter,
                                           Set<OpenVpnClientState> anonVpnClients) {
        if (wireGuardProviderState == null) {
            return List.of();
        }
        return providerDeviceIpsForIds(ipAddressFilter, anonVpnClients,
                wireGuardProviderState.getDeviceIds());
    }

    private List<String> providerBlockedDeviceIps(IpAddressFilter ipAddressFilter,
                                                  Set<OpenVpnClientState> anonVpnClients) {
        if (wireGuardProviderState == null) {
            return List.of();
        }
        List<String> blockedIds = wireGuardProviderState.getIpv6BlockedDeviceIds();
        if (blockedIds.isEmpty()) {
            blockedIds = wireGuardProviderState.getDeviceIds();
        }
        return providerDeviceIpsForIds(ipAddressFilter, anonVpnClients, blockedIds);
    }

    private List<String> providerDeviceIpsForIds(IpAddressFilter ipAddressFilter,
                                                 Set<OpenVpnClientState> anonVpnClients,
                                                 List<String> runtimeDeviceIds) {
        if (runtimeDeviceIds == null || runtimeDeviceIds.isEmpty()) {
            return List.of();
        }
        Set<String> deviceIds = new LinkedHashSet<>(runtimeDeviceIds);
        List<String> ips = ipAddressFilter.getDevicesIps(deviceIds);
        if (ips == null || ips.isEmpty()) {
            return List.of();
        }
        Set<String> excluded = new HashSet<>();
        List<String> torIps = ipAddressFilter.getTorDevicesIps();
        if (torIps != null) {
            excluded.addAll(torIps);
        }
        if (anonVpnClients != null) {
            for (OpenVpnClientState client : anonVpnClients) {
                if (client == null || client.getDevices() == null || client.getDevices().isEmpty()) {
                    continue;
                }
                List<String> vpnIps = ipAddressFilter.getDevicesIps(client.getDevices());
                if (vpnIps != null) {
                    excluded.addAll(vpnIps);
                }
            }
        }
        Set<String> result = new TreeSet<>();
        for (String ip : ips) {
            if (ip != null && !excluded.contains(ip)) {
                result.add(ip);
            }
        }
        return new ArrayList<>(result);
    }

    private List<String> providerGuardIpv6Cidrs() {
        List<String> result = new ArrayList<>();
        List<String> source = wireGuardProviderState.getGuardEffectiveIpv6Cidrs();
        if (source.isEmpty()) {
            source = wireGuardProviderState.getEffectiveIpv6Cidrs();
        }
        for (String raw : source) {
            if (raw == null) {
                continue;
            }
            try {
                result.add(Ipv6Cidr.parse(raw.trim()).toString());
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed runtime entries; the service validates them.
            }
        }
        return result;
    }

    private List<String> providerTunnelIpv6Addresses() {
        List<String> result = new ArrayList<>();
        for (String raw : wireGuardProviderState.getTunnelIpv6Addresses()) {
            if (raw == null) {
                continue;
            }
            String value = raw.trim();
            if (!value.contains("/")) {
                value = value + "/128";
            }
            try {
                result.add(Ipv6Cidr.parse(value).getNetworkAddress());
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed runtime entries; the service validates them.
            }
        }
        return result;
    }

    public void setWireGuardUlaPrefix(String ulaPrefix) {
        try {
            String canonical = WireGuardIpv6Addressing.canonicalUlaPrefix(ulaPrefix);
            wireGuardUlaPrefix = canonical;
            wireGuardServerAddress = WireGuardIpv6Addressing.serverAddress(canonical);
        } catch (IllegalArgumentException e) {
            wireGuardUlaPrefix = null;
            wireGuardServerAddress = null;
        }
    }

    public void setWireGuardPeers(Collection<WireGuardPeer> peers) {
        wireGuardPeerAddresses.clear();
        wireGuardLanAccessAddresses.clear();
        if (peers == null || wireGuardUlaPrefix == null) {
            return;
        }
        for (WireGuardPeer peer : peers) {
            if (peer == null) {
                continue;
            }
            String allowedIp6 = peer.getAllowedIp6();
            if (!WireGuardIpv6Addressing.isPeerIpv6ForIpv4(allowedIp6, wireGuardUlaPrefix, peer.getAllowedIp())) {
                continue;
            }
            wireGuardPeerAddresses.add(allowedIp6);
            if (peer.isAllowLanAccess()) {
                wireGuardLanAccessAddresses.add(allowedIp6);
            }
        }
    }

    private String selectTargetIp() {
        return ownIpAddress;
    }

    private String selectTargetIp(String ip) {
        return selectTargetIp(); // TODO: not yet implemented
    }

    private Rule autoInputForSource(String sourceIp) {
        return new Rule().input(standardInterface).sourceIp(sourceIp); // TODO: not yet implemented
    }

    public boolean isMobileClient(String ip) {
        return false; // TODO: not yet implemented
    }

    private boolean mobileVpnServerActive() {
        return false; // TODO: not yet implemented
    }
}
