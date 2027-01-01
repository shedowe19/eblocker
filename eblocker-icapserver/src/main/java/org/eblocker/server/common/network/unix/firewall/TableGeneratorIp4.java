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

import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.Ipv4Cidr;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.common.network.NetworkUtils;
import org.eblocker.server.common.util.Ip4Utils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

public class TableGeneratorIp4 extends TableGeneratorBase {
    private static final Logger LOG = LoggerFactory.getLogger(TableGeneratorIp4.class);

    // Must stay aligned with wireguard-server-control.
    private static final String WIREGUARD_INTERFACE = "wg0";
    // Must stay aligned with wireguard-provider-control.
    private static final String WIREGUARD_PROVIDER_INTERFACE = "wg1";
    private static final String WIREGUARD_SUBNET = "10.13.13.0/24";
    private static final String WIREGUARD_SERVER_ADDRESS = "10.13.13.1";
    private static final int WIREGUARD_SERVER_PORT = 51820;

    // fixed configuration parameters
    private final int mobileVpnSubnet;
    private final int mobileVpnNetmask;
    private final Integer squidUid;
    private final String dnsAccessDeniedIp;
    private final int parentalControlRedirectHttpPort;
    private final int parentalControlRedirectHttpsPort;
    private final String fallbackIp;
    private final String malwareIpSetName;
    private final int mobileVpnServerPort;

    private String mobileVpnIpAddress;
    private String gatewayIpAddress;
    private String networkMask;

    private boolean wireGuardServerEnabled;

    private WireGuardProviderRuntimeState wireGuardProviderState;

    private final Set<String> wireGuardLanAccessIps = new TreeSet<>();

    private final Rule wireGuardInput = new Rule().input(WIREGUARD_INTERFACE);

    @Inject
    public TableGeneratorIp4(@Named("network.interface.name") String standardInterface,
                             @Named("network.vpn.interface.name") String mobileVpnInterface,
                             @Named("network.vpn.subnet.ip") String mobileVpnSubnet,
                             @Named("network.vpn.subnet.netmask") String mobileVpnNetmask,
                             @Named("proxyPort") int proxyPort,
                             @Named("proxyHTTPSPort") int proxyHTTPSPort,
                             @Named("quic.proxy.port") int quicProxyPort,
                             @Named("squid.uid") Integer squidUid,
                             @Named("httpPort") int httpPort,
                             @Named("httpsPort") int httpsPort,
                             @Named("parentalControl.redirect.ip") String parentalControlRedirectIp,
                             @Named("parentalControl.redirect.http.port") int parentalControlRedirectHttpPort,
                             @Named("parentalControl.redirect.https.port") int parentalControlRedirectHttpsPort,
                             @Named("network.control.bar.host.fallback.ip") String fallbackIp,
                             @Named("malware.filter.ipset.name") String malwareIpSetName,
                             @Named("openvpn.server.port") int mobileVpnServerPort,
                             @Named("dns.server.port") int localDnsPort,
                             @Named("tor.port") int torPort,
                             @Named("tor.dns.port") int torDnsPort,
                             @Named("tor.mark") int torMark
                          ) {
        super(standardInterface, mobileVpnInterface, httpPort, httpsPort, proxyPort, proxyHTTPSPort, quicProxyPort, localDnsPort, torPort, torDnsPort, torMark);
        this.mobileVpnSubnet = Ip4Utils.convertIpStringToInt(mobileVpnSubnet);
        this.mobileVpnNetmask = Ip4Utils.convertIpStringToInt(mobileVpnNetmask);
        this.squidUid = squidUid;
        this.dnsAccessDeniedIp = parentalControlRedirectIp;
        this.parentalControlRedirectHttpPort = parentalControlRedirectHttpPort;
        this.parentalControlRedirectHttpsPort = parentalControlRedirectHttpsPort;
        this.malwareIpSetName = malwareIpSetName;
        this.fallbackIp = fallbackIp;
        this.mobileVpnServerPort = mobileVpnServerPort;
    }

    public Table generateNatTable(IpAddressFilter ipAddressFilter, Set<OpenVpnClientState> anonVpnClients) {
        Table natTable = new Table("nat");

        Chain preRouting = natTable.chain("PREROUTING").accept();
        natTable.chain("INPUT").accept();
        Chain output = natTable.chain("OUTPUT").accept();
        Chain postRouting = natTable.chain("POSTROUTING").accept();

        // always answer dns queries directed at eblocker (UDP and TCP)
        preRouting
                .rule(new Rule(standardInput).dns().destinationIp(ownIpAddress).redirectTo(ownIpAddress, localDnsPort))
                .rule(new Rule(standardInput).dnsTcp().destinationIp(ownIpAddress).redirectTo(ownIpAddress, localDnsPort));

        // Device-bound Tor probe traffic enters on the root-helper veth
        // ebtorp0 without a LAN MAC. Redirect only known strict-device source
        // addresses to CoreDNS exactly like LAN DNS directed at eBlocker; no
        // interface-wide redirect.
        if (torProbeIngressActive() && ownIpAddress != null) {
            for (String ip : torStrictState.getIp4Addresses()) {
                preRouting
                        .rule(new Rule(probeInput).sourceIp(ip).dns().destinationIp(ownIpAddress)
                                .redirectTo(ownIpAddress, localDnsPort))
                        .rule(new Rule(probeInput).sourceIp(ip).dnsTcp().destinationIp(ownIpAddress)
                                .redirectTo(ownIpAddress, localDnsPort));
            }
        }

        if (mobileVpnServerActive()) {
            preRouting
                    .rule(new Rule(mobileVpnInput).dns().destinationIp(mobileVpnIpAddress).redirectTo(mobileVpnIpAddress, localDnsPort))
                    .rule(new Rule(mobileVpnInput).dnsTcp().destinationIp(mobileVpnIpAddress).redirectTo(mobileVpnIpAddress, localDnsPort));
        }

        // WireGuard tunnel peers get routed/NAT and DNS only (no Squid/Tor
        // redirects). DNS to the tunnel resolver is always answered by CoreDNS;
        // when the DNS firewall is enabled all wg0 DNS is redirected.
        if (wireGuardServerEnabled) {
            preRouting
                    .rule(new Rule(wireGuardInput).dns().destinationIp(WIREGUARD_SERVER_ADDRESS)
                            .redirectTo(WIREGUARD_SERVER_ADDRESS, localDnsPort))
                    .rule(new Rule(wireGuardInput).dnsTcp().destinationIp(WIREGUARD_SERVER_ADDRESS)
                            .redirectTo(WIREGUARD_SERVER_ADDRESS, localDnsPort));
            if (dnsEnabled) {
                preRouting
                        .rule(new Rule(wireGuardInput).dns()
                                .redirectTo(WIREGUARD_SERVER_ADDRESS, localDnsPort))
                        .rule(new Rule(wireGuardInput).dnsTcp()
                                .redirectTo(WIREGUARD_SERVER_ADDRESS, localDnsPort));
            }
        }

        // Redirect port 80 & 443 to icapserver backend for user friendly URLs if not running in server mode
        if (serverEnvironment) {
            preRouting.rule(new Rule(standardInput).http().destinationIp(ownIpAddress).returnFromChain());
        } else {
            preRouting
                    .rule(new Rule().http().destinationIp(ownIpAddress).redirectTo(ownIpAddress, httpPort))
                    .rule(new Rule().https().destinationIp(ownIpAddress).redirectTo(ownIpAddress, httpsPort))
                    .rule(new Rule().http().destinationIp(fallbackIp).redirectTo(fallbackIp, httpPort))
                    .rule(new Rule().https().destinationIp(fallbackIp).redirectTo(fallbackIp, httpsPort));
        }

        if (mobileVpnServerActive()) {
            preRouting
                    .rule(new Rule(mobileVpnInput).http().destinationIp(mobileVpnIpAddress).redirectTo(mobileVpnIpAddress, httpPort))
                    .rule(new Rule(mobileVpnInput).https().destinationIp(mobileVpnIpAddress).redirectTo(mobileVpnIpAddress, httpsPort));
        }

        ipAddressFilter.getDisabledDevicesIps().forEach(ip -> preRouting
                .rule(autoInputForSource(ip).returnFromChain()));
        ipAddressFilter.getDisabledDevicesMacs().forEach(mac -> preRouting
                .rule(new Rule(standardInput).macSource(mac).returnFromChain()));

        if (dnsEnabled) {
            preRouting
                    // redirect all dns traffic (UDP and TCP) to dns-server
                    .rule(new Rule(standardInput).dns().redirectTo(ownIpAddress, localDnsPort))
                    .rule(new Rule(standardInput).dnsTcp().redirectTo(ownIpAddress, localDnsPort))
                    // redirect blocked http / https traffic to redirect-service
                    .rule(new Rule().destinationIp(dnsAccessDeniedIp).http().redirectTo(dnsAccessDeniedIp, parentalControlRedirectHttpPort))
                    .rule(new Rule().destinationIp(dnsAccessDeniedIp).https().redirectTo(dnsAccessDeniedIp, parentalControlRedirectHttpsPort));
        }

        if (mobileVpnServerActive()) {
            preRouting
                    .rule(new Rule(mobileVpnInput).dns().redirectTo(mobileVpnIpAddress, localDnsPort))
                    .rule(new Rule(mobileVpnInput).dnsTcp().redirectTo(mobileVpnIpAddress, localDnsPort));
        }

        // no local traffic to be processed by squid and icap
        Rule tcpReturn = new Rule(standardInput).tcp().returnFromChain();
        Rule tcpReturnVpn = new Rule(mobileVpnInput).tcp().returnFromChain();
        preRouting
                .rule(new Rule(tcpReturn).destinationIp(NetworkUtils.privateClassC))
                .rule(new Rule(tcpReturn).destinationIp(NetworkUtils.privateClassB))
                .rule(new Rule(tcpReturn).destinationIp(NetworkUtils.privateClassA))
                .rule(new Rule(tcpReturn).destinationIp(NetworkUtils.linkLocal))
                .rule(new Rule(tcpReturn).destinationIp(fallbackIp))
                .rule(new Rule(tcpReturnVpn).destinationIp(NetworkUtils.privateClassC))
                .rule(new Rule(tcpReturnVpn).destinationIp(NetworkUtils.privateClassB))
                .rule(new Rule(tcpReturnVpn).destinationIp(NetworkUtils.privateClassA))
                .rule(new Rule(tcpReturnVpn).destinationIp(NetworkUtils.linkLocal))
                .rule(new Rule(tcpReturnVpn).destinationIp(fallbackIp));

        // Parental Control: redirect http(s) traffic to access denied page
        ipAddressFilter.getAccessRestrictedIps().forEach(ip -> {
            preRouting
                    .rule(autoInputForSource(ip).http().redirectTo(ownIpAddress, parentalControlRedirectHttpPort))
                    .rule(autoInputForSource(ip).https().redirectTo(ownIpAddress, parentalControlRedirectHttpsPort));
        });

        // Redirect port 80 to the proxy:
        preRouting.rule(new Rule(standardInput).http().redirectTo(ownIpAddress, proxyPort));

        if (mobileVpnServerActive()) {
            preRouting.rule(new Rule(mobileVpnInput).http().redirectTo(mobileVpnIpAddress, proxyPort));
        }

        // Provider-selected devices must not use the local QUIC proxy (its
        // upstream sockets are unmarked and bypass tunnel/guard routing).
        // Skip the HTTP/3 redirect for them and reject UDP/443 in FORWARD
        // below, so clients fall back to TCP/Squid (marked/tunneled).
        if (providerQuicBlockActive()) {
            for (String ip : providerQuicBlockedIps(ipAddressFilter, anonVpnClients)) {
                preRouting.rule(autoInputForSource(ip).http3().returnFromChain());
            }
        }

        if (sslEnabled) {
            //Redirect only devices, which are enabled and SSL is enabled
            ipAddressFilter.getSslEnabledDevicesIps().stream()
                    .filter(ip -> !isMobileClient(ip) || mobileVpnServerActive())
                    .forEach(ip -> preRouting.rule(autoInputForSource(ip).https().redirectTo(selectTargetIp(ip), proxyHTTPSPort)));

            List<String> sslEnabledDevices = ipAddressFilter.getSslEnabledDevicesIps().stream()
                    .filter(ip -> !isMobileClient(ip) || mobileVpnServerActive())
                    .toList();
            if (!sslEnabledDevices.isEmpty()) {
                // no local QUIC traffic to be redirected to the QUIC proxy
                Rule quicReturn = new Rule(standardInput).http3().returnFromChain();
                Rule quicReturnVpn = new Rule(mobileVpnInput).http3().returnFromChain();
                preRouting
                        .rule(new Rule(quicReturn).destinationIp(NetworkUtils.privateClassC))
                        .rule(new Rule(quicReturn).destinationIp(NetworkUtils.privateClassB))
                        .rule(new Rule(quicReturn).destinationIp(NetworkUtils.privateClassA))
                        .rule(new Rule(quicReturn).destinationIp(NetworkUtils.linkLocal))
                        .rule(new Rule(quicReturn).destinationIp(fallbackIp))
                        .rule(new Rule(quicReturnVpn).destinationIp(NetworkUtils.privateClassC))
                        .rule(new Rule(quicReturnVpn).destinationIp(NetworkUtils.privateClassB))
                        .rule(new Rule(quicReturnVpn).destinationIp(NetworkUtils.privateClassA))
                        .rule(new Rule(quicReturnVpn).destinationIp(NetworkUtils.linkLocal))
                        .rule(new Rule(quicReturnVpn).destinationIp(fallbackIp));

                // Preserve Parental Control priority: leave UDP/443 to the FORWARD drop rule
                ipAddressFilter.getAccessRestrictedIps().forEach(ip ->
                        preRouting.rule(autoInputForSource(ip).http3().returnFromChain()));

                // Preserve Tor priority: Tor does not carry UDP/443, so leave it to the FORWARD reject rule
                ipAddressFilter.getTorDevicesIps().forEach(ip ->
                        preRouting.rule(autoInputForSource(ip).http3().returnFromChain()));

                //Redirect HTTP/3 (UDP/443) of SSL-enabled devices to the local QUIC proxy
                sslEnabledDevices.forEach(ip ->
                        preRouting.rule(autoInputForSource(ip).http3().redirectTo(selectTargetIp(ip), quicProxyPort)));
            }
        }

        // Redirect any ip / non-standard-ports known to host malware to squid for filtering
        if (malwareSetEnabled) {
            ipAddressFilter.getMalwareDevicesIps().stream()
                    .filter(ip -> !isMobileClient(ip) || mobileVpnServerActive())
                    .forEach(ip ->
                            preRouting.rule(autoInputForSource(ip)
                                    .tcp()
                                    .matchSet(true, malwareIpSetName, "dst", "dst")
                                    .redirectTo(selectTargetIp(ip), proxyPort)));
        }

        // Redirect all traffic from tor-clients
        ipAddressFilter.getTorDevicesIps()
                .forEach(ip -> {
                    if (!dnsEnabled) {
                        // Tor's DNSPort is UDP-only; TCP/53 from Tor clients continues to use the Tor TransPort redirect below.
                        preRouting.rule(autoInputForSource(ip).dns().redirectTo(selectTargetIp(ip), torDnsPort));
                    }
                    preRouting.rule(autoInputForSource(ip).tcp().redirectTo(selectTargetIp(ip), torPort));
                });

        // The probe ingress veth must follow the device's Tor routing for TCP
        // (no direct path), scoped to known strict-device source addresses
        // only. DNS was already redirected to CoreDNS above; all other
        // probe-ingress traffic is dropped/rejected in the filter table.
        if (torProbeIngressActive() && ownIpAddress != null) {
            for (String ip : torStrictState.getIp4Addresses()) {
                preRouting.rule(new Rule(probeInput).sourceIp(ip).tcp()
                        .redirectTo(ownIpAddress, torPort));
            }
        }

        // nat local traffic to dns-server (UDP and TCP)
        Rule loopback = new Rule().output("lo");
        String localhost = "127.0.0.1";
        output
                .rule(new Rule(loopback).dns().sourceIp(localhost).destinationIp(localhost).redirectTo(localhost, localDnsPort))
                .rule(new Rule(loopback).dnsTcp().sourceIp(localhost).destinationIp(localhost).redirectTo(localhost, localDnsPort));

        // nat local traffic to default ports
        output.rule(new Rule(loopback).http().redirectTo(localhost, httpPort));
        output.rule(new Rule(loopback).https().redirectTo(localhost, httpsPort));

        // Send traffic from Squid marked with 0x100 to Tor
        output.rule(new Rule(standardOutput).matchMark(torMark).tcp().redirectTo(ownIpAddress, torPort));

        // masquerading
        if (masqueradeEnabled) {
            postRouting.rule(new Rule(standardOutput).masquerade());
        }

        // WireGuard full-tunnel clients always need source NAT on the standard
        // interface, independent of masqueradeEnabled (e.g. PLUG_AND_PLAY).
        if (wireGuardServerEnabled) {
            postRouting.rule(new Rule(standardOutput)
                    .sourceIp(WIREGUARD_SUBNET)
                    .masquerade());
        }

        // Enable masquerading for mobile VPN clients
        if (mobileVpnServerActive()) {
            ipAddressFilter.getMobileVpnDevicesIps()
                    .forEach(ip -> {
                        if (Ip4Utils.isInSubnet(Ip4Utils.convertIpStringToInt(ip), mobileVpnSubnet, mobileVpnNetmask)) {
                            postRouting.rule(new Rule(standardOutput).sourceIp(ip).masquerade());
                        }
                    });
        }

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

        // Outgoing WireGuard provider: source-NAT selected device traffic to
        // the tunnel address assigned by the provider and accept locally
        // generated tunnel-bound traffic (DNS probes). Only active once the
        // first handshake verified and marks/routes are installed.
        if (providerMarksActive()) {
            Rule outputProviderInterface = new Rule().output(WIREGUARD_PROVIDER_INTERFACE);
            postRouting.rule(new Rule(outputProviderInterface).masquerade());
            output.rule(new Rule(outputProviderInterface).accept());
        }
        return natTable;
    }

    public Table generateFilterTable(IpAddressFilter ipAddressFilter, Set<OpenVpnClientState> anonVpnClients) {
        Table filterTable = new Table("filter");

        Chain input = filterTable.chain("INPUT").accept();
        Chain forward = filterTable.chain("FORWARD").accept();
        Chain output = filterTable.chain("OUTPUT").accept();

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
        // DNS to CoreDNS and Tor TCP for known strict-device source addresses
        // may reach local services; all other input is dropped and all
        // forwarding rejected. This keeps ebtorp0 from becoming a bypass for
        // strict or non-strict device traffic.
        if (torProbeIngressActive() && ownIpAddress != null) {
            for (String ip : torStrictState.getIp4Addresses()) {
                input
                        .rule(new Rule(probeInput).sourceIp(ip).destinationIp(ownIpAddress)
                                .udp().destinationPort(localDnsPort).accept())
                        .rule(new Rule(probeInput).sourceIp(ip).destinationIp(ownIpAddress)
                                .tcp().destinationPort(localDnsPort).accept())
                        .rule(new Rule(probeInput).sourceIp(ip).destinationIp(ownIpAddress)
                                .tcp().destinationPort(torPort).accept());
            }
        }
        input.rule(new Rule(probeInput).drop());
        forward.rule(new Rule(probeInput).reject());

        // Provider kill-switch guard scaffolding (Phase 3a: STARTING guard
        // hold-down). Inserted before the private-destination accepts so
        // RFC1918 destinations cannot bypass the drop; DoT/DoQ rejects stay
        // ahead of it.
        if (providerGuardActive()) {
            addProviderGuardRules(filterTable, forward, ipAddressFilter, anonVpnClients);
            addProviderGuardOutputRules(filterTable, output);
        }

        // WireGuard is UDP only. Allow UDP/51820 before generic server-mode
        // restrictions so TCP/51820 remains closed.
        if (wireGuardServerEnabled) {
            input.rule(new Rule(standardInput)
                    .udp()
                    .destinationPort(WIREGUARD_SERVER_PORT)
                    .accept());
        }

        LOG.info("Firewall eBlocker mode: {}", serverEnvironment);
        if (serverEnvironment) {
            LOG.info("Server mode: Setting firewall resctrictions");
            Rule dropNonStdPorts = new Rule(standardInput)
                    .states(true, Rule.State.NEW)
                    .destinationPorts(false, Rule.SSH_PORT, Rule.HTTP_PORT, Rule.HTTPS_PORT, mobileVpnServerPort)
                    .drop();
            input.rule(new Rule(dropNonStdPorts).tcp());
            input.rule(new Rule(dropNonStdPorts).udp());
            input.rule(new Rule(mobileVpnInput).tcp().destinationPort(httpPort).returnFromChain());
            input.rule(new Rule(mobileVpnInput).tcp().destinationPort(proxyHTTPSPort).returnFromChain());
        }

        // Explicit per-peer LAN permissions precede the blanket WireGuard
        // private-network deny rules.
        if (wireGuardServerEnabled) {
            wireGuardLanAccessIps.forEach(ip -> forward
                    .rule(new Rule(wireGuardInput).sourceIp(ip).destinationIp(NetworkUtils.privateClassC).accept())
                    .rule(new Rule(wireGuardInput).sourceIp(ip).destinationIp(NetworkUtils.privateClassB).accept())
                    .rule(new Rule(wireGuardInput).sourceIp(ip).destinationIp(NetworkUtils.privateClassA).accept())
                    .rule(new Rule(wireGuardInput).sourceIp(ip).destinationIp(NetworkUtils.linkLocal).accept()));

            // Safe default: every other WireGuard peer is denied access to
            // private and link-local networks.
            forward
                    .rule(new Rule(wireGuardInput).destinationIp(NetworkUtils.privateClassC).reject())
                    .rule(new Rule(wireGuardInput).destinationIp(NetworkUtils.privateClassB).reject())
                    .rule(new Rule(wireGuardInput).destinationIp(NetworkUtils.privateClassA).reject())
                    .rule(new Rule(wireGuardInput).destinationIp(NetworkUtils.linkLocal).reject());
        }

        // allow some mobile clients access to local networks
        if (mobileVpnServerActive()) {
            ipAddressFilter.getMobileVpnDevicesPrivateNetworkAccessIps().stream()
                    .filter(ip -> Ip4Utils.isInSubnet(Ip4Utils.convertIpStringToInt(ip), mobileVpnSubnet, mobileVpnNetmask))
                    .forEach(ip -> forward
                            .rule(new Rule(mobileVpnInput).sourceIp(ip).destinationIp(NetworkUtils.privateClassC).accept())
                            .rule(new Rule(mobileVpnInput).sourceIp(ip).destinationIp(NetworkUtils.privateClassB).accept())
                            .rule(new Rule(mobileVpnInput).sourceIp(ip).destinationIp(NetworkUtils.privateClassA).accept())
                            .rule(new Rule(mobileVpnInput).sourceIp(ip).destinationIp(NetworkUtils.linkLocal).accept()));
        }

        // reject all traffic from mobile clients to local networks
        forward
                .rule(new Rule(mobileVpnInput).destinationIp(NetworkUtils.privateClassC).reject())
                .rule(new Rule(mobileVpnInput).destinationIp(NetworkUtils.privateClassB).reject())
                .rule(new Rule(mobileVpnInput).destinationIp(NetworkUtils.privateClassA).reject())
                .rule(new Rule(mobileVpnInput).destinationIp(NetworkUtils.linkLocal).reject());

        // do not block traffic to private IP addresses, e.g. routers (with DNS), printers, NAS devices, etc.
        forward
                .rule(new Rule(standardInput).destinationIp(NetworkUtils.privateClassC).accept())
                .rule(new Rule(standardInput).destinationIp(NetworkUtils.privateClassB).accept())
                .rule(new Rule(standardInput).destinationIp(NetworkUtils.privateClassA).accept());

        // Provider-selected devices' HTTP/3 (UDP/443) is rejected so QUIC
        // cannot bypass the provider tunnel/kill-switch via the unmarked QUIC
        // proxy; clients fall back to TCP/Squid. Local/private destinations
        // were already accepted above.
        if (providerQuicBlockActive()) {
            for (String ip : providerQuicBlockedIps(ipAddressFilter, anonVpnClients)) {
                forward.rule(new Rule(standardInput).sourceIp(ip).http3().reject());
            }
        }

        // Drop all traffic which has not been diverted to redsocks / tor here
        ipAddressFilter.getTorDevicesIps()
                .forEach(ip -> forward.rule(new Rule(standardInput).sourceIp(ip).reject()));

        // Parental Control: Drop all non-http(s) packets and interrupt connections redirected to squid
        ipAddressFilter.getAccessRestrictedIps().forEach(ip -> {
            forward.rule(autoInputForSource(ip).drop());
            input
                    .rule(autoInputForSource(ip).tcp().destinationPort(proxyPort).reject())
                    .rule(autoInputForSource(ip).tcp().destinationPort(proxyHTTPSPort).reject());
        });

        // drop all non http/https connections on access denied ip
        if (dnsEnabled) {
            Rule dstIp = new Rule().destinationIp(dnsAccessDeniedIp);
            input
                    .rule(new Rule(dstIp).tcp().destinationPort(parentalControlRedirectHttpPort).accept())
                    .rule(new Rule(dstIp).tcp().destinationPort(parentalControlRedirectHttpsPort).accept())
                    .rule(new Rule(dstIp).drop());
        }

        // HTTP/3 for SSL-enabled devices is redirected to the local QUIC proxy via NAT.
        // No HTTP/3-specific FORWARD reject is generated; Tor and Parental Control rules above still apply.

        for (OpenVpnClientState client : anonVpnClients) {
            List<String> clientIps = ipAddressFilter.getDevicesIps(client.getDevices());
            if (client.getState() == OpenVpnClientState.State.PENDING_RESTART) {
                // disable forwarding all traffic to non-local networks to prevent leaking packets while vpn is re-established
                clientIps.forEach(ip -> forward.rule(new Rule(standardInput).sourceIp(ip).drop()));
            }
        }

        // restrict access from public addresses
        if (!serverEnvironment) {
            // allow access to eBlocker's ports from private addresses
            input
                    .rule(new Rule(standardInput).sourceIp(NetworkUtils.privateClassC).accept())
                    .rule(new Rule(standardInput).sourceIp(NetworkUtils.privateClassB).accept())
                    .rule(new Rule(standardInput).sourceIp(NetworkUtils.privateClassA).accept())
                    .rule(new Rule(standardInput).sourceIp(NetworkUtils.linkLocal).accept());

            // and to eBlocker Mobile port from all addresses
            input.rule(new Rule(standardInput).udp().destinationPort(mobileVpnServerPort).accept());

            // allow responses to DNS, Squid, etc.
            input.rule(new Rule(standardInput).states(true, Rule.State.ESTABLISHED, Rule.State.RELATED).accept());

            // block everything else from public addresses
            input.rule(new Rule(standardInput).drop());
        }

        return filterTable;
    }

    public Table generateMangleTable(IpAddressFilter ipAddressFilter, Set<OpenVpnClientState> anonVpnClients) {
        Table mangleTable = new Table("mangle");

        //create vpn-routing or decision chain
        Chain vpnRouter = mangleTable.chain("vpn-router");
        Chain output = mangleTable.chain("OUTPUT");
        Chain preRouting = mangleTable.chain("PREROUTING");
        Chain postRouting = mangleTable.chain("POSTROUTING");
        Chain accountIn = mangleTable.chain("ACCOUNT-IN");
        Chain accountOut = mangleTable.chain("ACCOUNT-OUT");

        final Rule jumpToVpnChain = new Rule().jumpToChain(vpnRouter.getName());
        output.rule(jumpToVpnChain);
        if (torStrictState != null && torStrictState.hasStrictDevices()) {
            Chain torStrict = mangleTable.chain("TOR-STRICT");
            preRouting.rule(new Rule().jumpToChain(torStrict.getName()));
            addTorStrictRules(torStrict);
        }
        preRouting.rule(jumpToVpnChain);

        //do not route packets from the default gateway through any vpn tunnel -> FIXME this part has to be kept up-to-date, when the gateway IP address changes
        if (gatewayIpAddress != null) {
            vpnRouter.rule(new Rule().sourceIp(gatewayIpAddress).returnFromChain());
        }

        //do not route packets for the localnet through the VPN tunnels
        final String localnetString = Ip4Utils.getSubnet(ownIpAddress, networkMask);
        vpnRouter.rule(new Rule().destinationIp(localnetString).returnFromChain());

        List<String> enabledDevicesIps = ipAddressFilter.getEnabledDevicesIps();

        // traffic account incoming
        accountIn
                // exclude private networks
                .rule(new Rule(standardInput).destinationIp(NetworkUtils.privateClassA).returnFromChain())
                .rule(new Rule(standardInput).destinationIp(NetworkUtils.privateClassB).returnFromChain())
                .rule(new Rule(standardInput).destinationIp(NetworkUtils.privateClassC).returnFromChain())
                // exclude multi cast ips
                .rule(new Rule(standardInput).destinationIp("224.0.0.0/4").returnFromChain())
                .rule(new Rule(standardInput).destinationIp("240.0.0.0/4").returnFromChain());

        enabledDevicesIps.forEach(ip -> accountIn.rule(autoInputForSource(ip).returnFromChain()));

        // traffic account outgoing
        Rule notSquid = new Rule(standardOutput).ownerUid(false, squidUid).returnFromChain();
        accountOut
                // do not account traffic from local networks (but account traffic from squid as this is seen in this chain as coming from local host)
                .rule(new Rule(notSquid).sourceIp(NetworkUtils.privateClassA))
                .rule(new Rule(notSquid).sourceIp(NetworkUtils.privateClassB))
                .rule(new Rule(notSquid).sourceIp(NetworkUtils.privateClassC));

        enabledDevicesIps.forEach(ip -> accountOut.rule(new Rule().output(selectInterfaceForSource(ip)).destinationIp(ip).returnFromChain()));

        preRouting.rule(new Rule().jumpToChain(accountIn.getName()));
        postRouting.rule(new Rule().jumpToChain(accountOut.getName()));

        // Outgoing WireGuard provider: mark selected device traffic and the
        // tunnel-bound locally generated traffic with the provider fwmark.
        // Marking is unconditional per source IP; CUSTOM/LAN_ONLY tables only
        // hold explicit CIDR routes so unlisted destinations fall through to
        // the main table (WAN). Conflicting Tor/VPN Connect devices are
        // excluded so no device is ever marked by two providers.
        if (providerMarksActive()) {
            vpnRouter
                    .rule(new Rule().destinationIp(NetworkUtils.linkLocal).returnFromChain())
                    .rule(new Rule().destinationIp("224.0.0.0/4").returnFromChain())
                    .rule(new Rule().destinationIp("240.0.0.0/4").returnFromChain());
            Rule providerMark = new Rule().setMark(wireGuardProviderState.getRoute());
            for (String ip : providerDeviceIps(ipAddressFilter, anonVpnClients)) {
                vpnRouter.rule(new Rule(providerMark).sourceIp(ip));
            }
            for (String tunnelAddress : providerTunnelIpv4Addresses()) {
                output.rule(new Rule(providerMark).sourceIp(tunnelAddress));
            }
        }

        for (OpenVpnClientState client : anonVpnClients) {
            List<String> clientIps = ipAddressFilter.getDevicesIps(client.getDevices());
            if (client.getState() == OpenVpnClientState.State.ACTIVE) {
                // mark VPN traffic
                Rule markClientRoute = new Rule().setMark(client.getRoute());
                clientIps.forEach(ip -> vpnRouter.rule(new Rule(markClientRoute).sourceIp(ip)));

                // mark locally generated packets (e.g. by eblocker-dns)
                if (client.getLocalEndpointIp() != null) {
                    output.rule(new Rule(markClientRoute).sourceIp(client.getLocalEndpointIp()));
                }
            }
        }
        return mangleTable;
    }


    private void addTorStrictRules(Chain torStrict) {
        List<String> eblockerIps = new ArrayList<>(torStrictState.getEblockerIp4());
        if (eblockerIps.isEmpty() && ownIpAddress != null && !ownIpAddress.trim().isEmpty()) {
            eblockerIps.add(ownIpAddress);
        }
        // Known strict device IPv4 addresses first (IP-keyed rules also serve
        // the slice-B device-bound probe path without a matching LAN MAC).
        if (torStrictState.isActive()) {
            for (String ip : torStrictState.getIp4Addresses()) {
                torStrict.rule(new Rule().sourceIp(ip).http3().drop());
                torStrict.rule(new Rule().sourceIp(ip).returnFromChain());
            }
        } else {
            for (String ip : torStrictState.getIp4Addresses()) {
                for (String eblockerIp : eblockerIps) {
                    torStrict.rule(new Rule().sourceIp(ip).dns().destinationIp(eblockerIp).returnFromChain());
                    torStrict.rule(new Rule().sourceIp(ip).dnsTcp().destinationIp(eblockerIp).returnFromChain());
                }
                torStrict.rule(new Rule().sourceIp(ip).drop());
            }
        }
        // ACTIVE-only DHCP client exception before the MAC DROP so a strict
        // device can obtain/renew its lease after reboot/lease expiry.
        // Restricted to UDP src 68/dst 67 from 0.0.0.0 to broadcast/subnet
        // broadcast/eBlocker/gateway destinations (no general egress).
        // OUTAGE keeps drop-all (no DHCP during outage per Q1).
        if (torStrictState.isActive()) {
            for (String mac : torStrictState.getMacAddresses()) {
                for (String destination : dhcpDestinations()) {
                    torStrict.rule(new Rule().sourceIp("0.0.0.0").destinationIp(destination)
                            .macSource(mac).udp().sourcePort(68).destinationPort(67).returnFromChain());
                }
            }
        }
        // Fail-closed per strict device MAC: any secondary/spoofed/new IPv4
        // that is not one of the known addresses above is dropped in every
        // state (incl. LAN). DNS for unknown IPv4 is deliberately not allowed
        // by MAC because the CoreDNS blocked/resolver mapping is IP-keyed.
        for (String mac : torStrictState.getMacAddresses()) {
            torStrict.rule(new Rule().macSource(mac).drop());
        }
        torStrict.rule(new Rule().returnFromChain());
    }

    private List<String> dhcpDestinations() {
        Set<String> destinations = new java.util.TreeSet<>();
        destinations.add("255.255.255.255");
        String subnetBroadcast = subnetBroadcast();
        if (subnetBroadcast != null) {
            destinations.add(subnetBroadcast);
        }
        if (ownIpAddress != null && !ownIpAddress.trim().isEmpty()) {
            destinations.add(ownIpAddress.trim());
        }
        if (gatewayIpAddress != null && !gatewayIpAddress.trim().isEmpty()) {
            destinations.add(gatewayIpAddress.trim());
        }
        return new ArrayList<>(destinations);
    }

    private String subnetBroadcast() {
        if (ownIpAddress == null || ownIpAddress.trim().isEmpty() || networkMask == null || networkMask.trim().isEmpty()) {
            return null;
        }
        try {
            int ip = Ip4Utils.convertIpStringToInt(ownIpAddress.trim());
            int mask = Ip4Utils.convertIpStringToInt(networkMask.trim());
            return Ip4Utils.convertIpIntToString((ip & mask) | ~mask);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void addProviderGuardRules(Table table, Chain forward, IpAddressFilter ipAddressFilter,
                                       Set<OpenVpnClientState> anonVpnClients) {
        Chain guard = table.chain("provider-guard");
        forward.rule(new Rule().jumpToChain(guard.getName()));
        List<String> deviceIps = providerGuardDeviceIps(ipAddressFilter, anonVpnClients);
        String localnetString = providerLocalnet();
        boolean fullTunnel = providerGuardFullTunnel();
        List<String> cidrs = fullTunnel ? List.of() : providerGuardCidrs();
        for (String ip : deviceIps) {
            if (localnetString != null) {
                guard.rule(new Rule().sourceIp(ip).destinationIp(localnetString).returnFromChain());
            }
            if (gatewayIpAddress != null) {
                guard.rule(new Rule().sourceIp(ip).destinationIp(gatewayIpAddress).returnFromChain());
            }
            if (fullTunnel) {
                guard.rule(new Rule().sourceIp(ip).drop());
            } else {
                for (String cidr : cidrs) {
                    guard.rule(new Rule().sourceIp(ip).destinationIp(cidr).drop());
                }
            }
        }
    }

    /**
     * Kill-switch guard for locally generated tunnel-bound traffic (Squid
     * HTTP(S) marked with tcp_outgoing_mark and eBlocker DNS queries marked
     * in OUTPUT because their source is the tunnel address). Only packets
     * carrying the provider fwmark are affected so eBlocker management,
     * updates, NTP and local services stay on WAN; localnet/gateway
     * destinations remain reachable.
     */
    private void addProviderGuardOutputRules(Table table, Chain output) {
        if (wireGuardProviderState == null || !validProviderRoute(wireGuardProviderState.getRoute())) {
            return;
        }
        Rule marked = new Rule().matchMark(wireGuardProviderState.getRoute());
        String localnetString = providerLocalnet();
        if (localnetString != null) {
            output.rule(new Rule(marked).destinationIp(localnetString).returnFromChain());
        }
        output.rule(new Rule(marked).destinationIp("127.0.0.0/8").returnFromChain());
        if (gatewayIpAddress != null) {
            output.rule(new Rule(marked).destinationIp(gatewayIpAddress).returnFromChain());
        }
        // CoreDNS queries to profile DNS resolvers are routed by destination
        // policy rules (unmarked); fail them closed while the kill-switch
        // guard is active so a missing tunnel cannot leak DNS over WAN.
        for (String dnsServer : providerGuardDnsServers()) {
            output.rule(new Rule().destinationIp(dnsServer).dns().drop());
            output.rule(new Rule().destinationIp(dnsServer).dnsTcp().drop());
        }
        if (providerGuardFullTunnel()) {
            output.rule(new Rule(marked).drop());
        } else {
            for (String cidr : providerGuardCidrs()) {
                output.rule(new Rule(marked).destinationIp(cidr).drop());
            }
        }
    }

    private String providerLocalnet() {
        return ownIpAddress != null && networkMask != null
                ? Ip4Utils.getSubnet(ownIpAddress, networkMask) : null;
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
        List<String> guardDeviceIds = wireGuardProviderState.getGuardDeviceIds();
        if (guardDeviceIds.isEmpty()) {
            return providerDeviceIps(ipAddressFilter, anonVpnClients);
        }
        return providerDeviceIpsForIds(ipAddressFilter, anonVpnClients, guardDeviceIds);
    }

    private boolean providerMarksActive() {
        return wireGuardProviderState != null
                && wireGuardProviderState.isMarksActive()
                && validProviderRoute(wireGuardProviderState.getRoute());
    }

    private boolean providerQuicBlockActive() {
        return providerMarksActive() || providerGuardActive();
    }

    private List<String> providerQuicBlockedIps(IpAddressFilter ipAddressFilter,
                                                Set<OpenVpnClientState> anonVpnClients) {
        Set<String> result = new LinkedHashSet<>(providerDeviceIps(ipAddressFilter, anonVpnClients));
        result.addAll(providerGuardDeviceIps(ipAddressFilter, anonVpnClients));
        return new ArrayList<>(result);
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
            if (!value.matches("^[0-9.]+$")) {
                continue;
            }
            try {
                result.add(Ipv4Cidr.parse(value + "/32").getNetworkAddress());
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed runtime entries; the service validates them.
            }
        }
        return result;
    }

    private boolean providerGuardActive() {
        return wireGuardProviderState != null
                && wireGuardProviderState.isGuardActive()
                && validProviderRoute(wireGuardProviderState.getRoute());
    }

    private static boolean validProviderRoute(Integer route) {
        return route != null && route >= 1 && route <= 254;
    }

    /**
     * Resolves the tracked device IPs assigned to the provider and removes any
     * device currently routed through Tor or VPN Connect (defense in depth for
     * the per-device mutual exclusion invariant).
     */
    private List<String> providerDeviceIps(IpAddressFilter ipAddressFilter,
                                           Set<OpenVpnClientState> anonVpnClients) {
        if (wireGuardProviderState == null) {
            return List.of();
        }
        return providerDeviceIpsForIds(ipAddressFilter, anonVpnClients,
                wireGuardProviderState.getDeviceIds());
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

    private List<String> providerGuardCidrs() {
        List<String> result = new ArrayList<>();
        List<String> source = wireGuardProviderState.getGuardEffectiveIpv4Cidrs();
        if (source.isEmpty()) {
            source = wireGuardProviderState.getEffectiveIpv4Cidrs();
        }
        for (String raw : source) {
            if (raw == null) {
                continue;
            }
            try {
                result.add(Ipv4Cidr.parse(raw.trim()).toString());
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed runtime entries; the service validates them.
            }
        }
        return result;
    }

    private List<String> providerTunnelIpv4Addresses() {
        List<String> result = new ArrayList<>();
        for (String raw : wireGuardProviderState.getTunnelIpv4Addresses()) {
            if (raw == null) {
                continue;
            }
            String value = raw.trim();
            if (!value.contains("/")) {
                value = value + "/32";
            }
            try {
                result.add(Ipv4Cidr.parse(value).getNetworkAddress());
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed runtime entries; the service validates them.
            }
        }
        return result;
    }

    /**
     * Is eBlocker Mobile active?
     */
    private boolean mobileVpnServerActive() {
        return mobileVpnServerEnabled && mobileVpnIpAddress != null;
    }

    /**
     * Creates a new firewall rule with the given sourceIp and automatically selected input interface
     */
    private Rule autoInputForSource(String sourceIp) {
        return new Rule().input(selectInterfaceForSource(sourceIp)).sourceIp(sourceIp);
    }

    private boolean isMobileClient(String ip) {
        return Ip4Utils.isInSubnet(Ip4Utils.convertIpStringToInt(ip), mobileVpnSubnet, mobileVpnNetmask);
    }

    private String selectInterfaceForSource(String ip) {
        return isMobileClient(ip) ? mobileVpnInterface : standardInterface;
    }

    private String selectTargetIp(String ip) {
        return isMobileClient(ip) ? mobileVpnIpAddress : ownIpAddress;
    }

    public void setWireGuardPeers(Collection<WireGuardPeer> peers) {
        wireGuardLanAccessIps.clear();
        if (peers == null) {
            return;
        }
        for (WireGuardPeer peer : peers) {
            if (peer == null || !peer.isAllowLanAccess() || !isValidWireGuardPeerAddress(peer.getAllowedIp())) {
                continue;
            }
            wireGuardLanAccessIps.add(peer.getAllowedIp());
        }
    }

    private boolean isValidWireGuardPeerAddress(String allowedIp) {
        if (allowedIp == null || !allowedIp.equals(allowedIp.trim())) {
            return false;
        }
        String prefix = "10.13.13.";
        String suffix = "/32";
        if (!allowedIp.startsWith(prefix) || !allowedIp.endsWith(suffix)) {
            return false;
        }
        String hostPart = allowedIp.substring(prefix.length(), allowedIp.length() - suffix.length());
        try {
            int host = Integer.parseInt(hostPart);
            return host >= 2 && host <= 254 && Integer.toString(host).equals(hostPart);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public void setWireGuardServerEnabled(boolean wireGuardServerEnabled) {
        this.wireGuardServerEnabled = wireGuardServerEnabled;
    }

    public void setWireGuardProviderState(WireGuardProviderRuntimeState wireGuardProviderState) {
        this.wireGuardProviderState = wireGuardProviderState;
    }

    public void setMobileVpnIpAddress(String mobileVpnIpAddress) {
        this.mobileVpnIpAddress = mobileVpnIpAddress;
    }

    public void setGatewayIpAddress(String gatewayIpAddress) {
        this.gatewayIpAddress = gatewayIpAddress;
    }

    public void setNetworkMask(String networkMask) {
        this.networkMask = networkMask;
    }

}
