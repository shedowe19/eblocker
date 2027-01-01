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
package org.eblocker.server.common.network.unix;

import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.eblocker.server.common.Environment;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.eblocker.server.common.network.Ip6PrefixMonitor;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.unix.firewall.IpAddressFilter;
import org.eblocker.server.common.network.unix.firewall.TableGeneratorBase;
import org.eblocker.server.common.network.unix.firewall.TableGeneratorIp6;
import org.eblocker.server.common.network.unix.firewall.TorStrictFirewallSnapshot;
import org.eblocker.server.http.service.ParentalControlAccessRestrictionsService;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.function.Supplier;

public class FirewallConfigurationIp6 extends FirewallConfigurationBase {
    private final TableGeneratorIp6 tableGenerator;
    private final ParentalControlAccessRestrictionsService restrictionsService;
    private final NetworkInterfaceWrapper networkInterface;
    private final Ip6PrefixMonitor ip6PrefixMonitor;
    private WireGuardProviderRuntimeState wireGuardProviderState;
    private TorStrictFirewallSnapshot torStrictState = TorStrictFirewallSnapshot.empty();

    @Inject
    public FirewallConfigurationIp6(
            @Named("network.unix.firewall.ip6.config.full.path") String configFullPath,
            @Named("network.unix.firewall.ip6.config.delta.path") String configDeltaPath,
            TableGeneratorIp6 tableGenerator,
            NetworkInterfaceWrapper networkInterface,
            ParentalControlAccessRestrictionsService restrictionsService,
            Environment environment,
            Ip6PrefixMonitor ip6PrefixMonitor) {
        super(Paths.get(configFullPath), Paths.get(configDeltaPath), environment);
        this.tableGenerator = tableGenerator;
        this.networkInterface = networkInterface;
        this.restrictionsService = restrictionsService;
        this.ip6PrefixMonitor = ip6PrefixMonitor;
    }

    public synchronized boolean enable(Set<Device> allDevices,
                                       Collection<OpenVpnClientState> anonVpnClients,
                                       boolean masquerade,
                                       boolean enableSSL,
                                       boolean enableEblockerDns,
                                       boolean enableOpenVpnServer,
                                       boolean enableMalwareSet,
                                       Supplier<Boolean> applyFirewallRules) throws IOException {
        return enable(allDevices, anonVpnClients, Collections.emptyList(), masquerade, enableSSL,
                enableEblockerDns, enableOpenVpnServer, false, false, null, enableMalwareSet,
                applyFirewallRules);
    }

    public synchronized boolean enable(Set<Device> allDevices,
                                       Collection<OpenVpnClientState> anonVpnClients,
                                       Collection<WireGuardPeer> wireGuardPeers,
                                       boolean masquerade,
                                       boolean enableSSL,
                                       boolean enableEblockerDns,
                                       boolean enableOpenVpnServer,
                                       boolean enableWireGuardServer,
                                       boolean enableWireGuardIpv6,
                                       String wireGuardIpv6Prefix,
                                       boolean enableMalwareSet,
                                       Supplier<Boolean> applyFirewallRules) throws IOException {
        tableGenerator.setWireGuardUlaPrefix(wireGuardIpv6Prefix);
        tableGenerator.setWireGuardServerEnabled(enableWireGuardServer && enableWireGuardIpv6);
        tableGenerator.setWireGuardPeers(wireGuardPeers);
        tableGenerator.setWireGuardProviderState(wireGuardProviderState);
        tableGenerator.setTorStrictState(torStrictState);
        return super.enable(allDevices, anonVpnClients, masquerade, enableSSL, enableEblockerDns,
                enableOpenVpnServer, enableMalwareSet, applyFirewallRules);
    }

    /**
     * Provider IPv6 runtime state (marks, NAT66, guard, IPv6 fail-closed
     * block) is derived from the persisted provider runtime snapshot read by
     * NetworkServicesUnix before applying the firewall.
     */
    public void setWireGuardProviderState(WireGuardProviderRuntimeState wireGuardProviderState) {
        this.wireGuardProviderState = wireGuardProviderState;
    }

    public void setTorStrictState(TorStrictFirewallSnapshot torStrictState) {
        this.torStrictState = torStrictState != null ? torStrictState : TorStrictFirewallSnapshot.empty();
    }

    @Override
    protected IpAddressFilter getIpAddressFilter(Set<Device> devices) {
        return new IpAddressFilter(devices, IpAddress::isIpv6, restrictionsService);
    }

    @Override
    protected TableGeneratorBase getTableGenerator() {
        Ip6Address ip6LinkLocalAddress = networkInterface.getIp6LinkLocalAddress();
        tableGenerator.setOwnIpAddress(ip6LinkLocalAddress != null ? ip6LinkLocalAddress.toString() : null);
        tableGenerator.setPrefixes(ip6PrefixMonitor.getCurrentPrefixes());
        return tableGenerator;
    }
}
