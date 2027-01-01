/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.NetworkConfiguration;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.common.service.FeatureToggleRouter;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class NetworkServicesUnixTest { // FIXME: there is also a NetworkServiceUnixTest testing the same class!

    private static final String APPLY_NETWORK_CONFIG_COMMAND = "apply_config";
    private static final String APPLY_FIREWALL_COMMAND = "apply_firewall";
    private static final String ENABLE_IP6_COMMAND = "enable_ip6";

    private FirewallConfigurationIp4 firewallConfiguration;
    private FirewallConfigurationIp6 firewallConfigurationIp6;
    private ScriptRunner scriptRunner;
    private NetworkServicesUnix networkServices;
    private DeviceService deviceService;
    private FeatureToggleRouter featureToggleRouter;
    private DataSource dataSource;

    @BeforeEach
    public void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        firewallConfiguration = Mockito.mock(FirewallConfigurationIp4.class);
        firewallConfigurationIp6 = Mockito.mock(FirewallConfigurationIp6.class);
        scriptRunner = Mockito.mock(ScriptRunner.class);
        deviceService = Mockito.mock(DeviceService.class);
        featureToggleRouter = Mockito.mock(FeatureToggleRouter.class);
        networkServices = new NetworkServicesUnix(dataSource, null, null, null, firewallConfiguration, firewallConfigurationIp6,
                null, null, null, scriptRunner, featureToggleRouter, 0, 0,
                APPLY_NETWORK_CONFIG_COMMAND, APPLY_FIREWALL_COMMAND, ENABLE_IP6_COMMAND,
                Mockito.mock(EblockerDnsServer.class), deviceService);
    }

    @Test
    public void testApplyNetworkConfigurationSuccess() throws IOException, InterruptedException {
        Mockito.when(scriptRunner.runScript(APPLY_NETWORK_CONFIG_COMMAND)).thenReturn(0);
        networkServices.applyNetworkConfiguration(new NetworkConfiguration());
        Mockito.verify(scriptRunner).runScript(APPLY_NETWORK_CONFIG_COMMAND);
    }

    @Test
    public void testApplyNetworkConfigurationFailure() throws IOException, InterruptedException {
        assertThrows(EblockerException.class, () -> {
            Mockito.when(scriptRunner.runScript(APPLY_NETWORK_CONFIG_COMMAND)).thenReturn(1);
            networkServices.applyNetworkConfiguration(new NetworkConfiguration());
            Mockito.verify(scriptRunner).runScript(APPLY_NETWORK_CONFIG_COMMAND);
        });
    }

    private void stubFirewallApplyFromSupplier() throws IOException {
        Mockito.when(firewallConfiguration.enable(Mockito.anySet(), Mockito.anySet(),
                Mockito.anyCollection(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any()))
                .thenAnswer(invocation -> ((Supplier<Boolean>) invocation.getArgument(9)).get());
        Mockito.when(firewallConfigurationIp6.enable(Mockito.anySet(), Mockito.anySet(),
                Mockito.anyCollection(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any(),
                Mockito.anyBoolean(), Mockito.any()))
                .thenAnswer(invocation -> ((Supplier<Boolean>) invocation.getArgument(11)).get());
    }

    @Test
    public void testEnableFirewallSuccess() throws IOException, InterruptedException {
        stubFirewallApplyFromSupplier();
        Mockito.when(scriptRunner.runScript(APPLY_FIREWALL_COMMAND, "IPv4")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(APPLY_FIREWALL_COMMAND, "IPv6")).thenReturn(0);
        Assertions.assertTrue(networkServices.enableFirewall(new HashSet<>(), new HashSet<>(),
                false, false, false, false, false));
        ArgumentCaptor<Supplier<Boolean>> captor = ArgumentCaptor.forClass(Supplier.class);
        Mockito.verify(firewallConfiguration).enable(Mockito.anySet(), Mockito.anySet(), Mockito.anyCollection(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), captor.capture());
        Assertions.assertTrue(captor.getValue().get());
        Mockito.verify(firewallConfigurationIp6).enable(Mockito.anySet(), Mockito.anySet(), Mockito.anyCollection(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.nullable(String.class),
                Mockito.anyBoolean(), captor.capture());
        Assertions.assertTrue(captor.getValue().get());
    }

    @Test
    public void testEnableFirewallFailure() throws IOException, InterruptedException {
        stubFirewallApplyFromSupplier();
        Mockito.when(scriptRunner.runScript(APPLY_FIREWALL_COMMAND, "IPv4")).thenReturn(1);
        Mockito.when(scriptRunner.runScript(APPLY_FIREWALL_COMMAND, "IPv6")).thenReturn(1);
        Assertions.assertFalse(networkServices.enableFirewall(new HashSet<>(), new HashSet<>(),
                false, false, false, false, false));
        ArgumentCaptor<Supplier<Boolean>> captor = ArgumentCaptor.forClass(Supplier.class);
        Mockito.verify(firewallConfiguration).enable(Mockito.anySet(), Mockito.anySet(), Mockito.anyCollection(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), captor.capture());
        Assertions.assertFalse(captor.getValue().get());
        Mockito.verify(firewallConfigurationIp6).enable(Mockito.anySet(), Mockito.anySet(), Mockito.anyCollection(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.nullable(String.class),
                Mockito.anyBoolean(), captor.capture());
        Assertions.assertFalse(captor.getValue().get());
    }

    @Test
    public void testEnableFirewallReturnsFalseWhenFirewallWriterThrows() throws IOException, InterruptedException {
        Mockito.when(firewallConfiguration.enable(Mockito.anySet(), Mockito.anySet(),
                Mockito.anyCollection(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any()))
                .thenThrow(new IOException("write failed"));
        Mockito.when(firewallConfigurationIp6.enable(Mockito.anySet(), Mockito.anySet(),
                Mockito.anyCollection(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any(),
                Mockito.anyBoolean(), Mockito.any())).thenReturn(true);
        Assertions.assertFalse(networkServices.enableFirewall(new HashSet<>(), new HashSet<>(),
                false, false, false, false, false));
        Mockito.verify(firewallConfigurationIp6).enable(Mockito.anySet(), Mockito.anySet(),
                Mockito.anyCollection(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any(),
                Mockito.anyBoolean(), Mockito.any());
    }

    @Test
    public void testEnableFirewallPassesWireGuardPeersAndFlagToIpv4Only() throws IOException, InterruptedException {
        stubFirewallApplyFromSupplier();
        Mockito.when(scriptRunner.runScript(APPLY_FIREWALL_COMMAND, "IPv4")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(APPLY_FIREWALL_COMMAND, "IPv6")).thenReturn(0);
        org.eblocker.server.common.data.wireguard.WireGuardPeer peer =
                new org.eblocker.server.common.data.wireguard.WireGuardPeer();
        peer.setAllowedIp("10.13.13.2/32");
        peer.setAllowLanAccess(true);
        java.util.List<org.eblocker.server.common.data.wireguard.WireGuardPeer> peers = java.util.List.of(peer);
        Mockito.when(dataSource.getAll(org.eblocker.server.common.data.wireguard.WireGuardPeer.class)).thenReturn(peers);
        Mockito.when(deviceService.getDevices(true)).thenReturn(java.util.Set.of());
        Mockito.when(dataSource.getWireGuardIpv6State()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn("fd12:3456:789a:1::/64");
        Assertions.assertTrue(networkServices.enableFirewall(new HashSet<>(), new HashSet<>(), peers,
                false, false, false, false, true, true, "fd12:3456:789a:1::/64", false));

        ArgumentCaptor<java.util.Collection<org.eblocker.server.common.data.wireguard.WireGuardPeer>> peerCaptor =
                ArgumentCaptor.forClass(java.util.Collection.class);
        ArgumentCaptor<Supplier<Boolean>> captor = ArgumentCaptor.forClass(Supplier.class);
        Mockito.verify(firewallConfiguration).enable(Mockito.anySet(), Mockito.anySet(), peerCaptor.capture(),
                Mockito.eq(false), Mockito.eq(false), Mockito.eq(false), Mockito.eq(false),
                Mockito.eq(true), Mockito.eq(false), captor.capture());
        Assertions.assertEquals(peers, new java.util.ArrayList<>(peerCaptor.getValue()));
        Assertions.assertTrue(captor.getValue().get());
        Mockito.verify(firewallConfigurationIp6).enable(Mockito.anySet(), Mockito.anySet(),
                Mockito.eq(peers), Mockito.eq(false), Mockito.eq(false), Mockito.eq(false), Mockito.eq(false),
                Mockito.eq(true), Mockito.eq(true), Mockito.eq("fd12:3456:789a:1::/64"),
                Mockito.eq(false), captor.capture());
        Assertions.assertTrue(captor.getValue().get());
    }

    @Test
    public void testEnableFirewallFiltersDeniedBoundPeersForIpv4AndIpv6() throws IOException, InterruptedException {
        stubFirewallApplyFromSupplier();
        Mockito.when(scriptRunner.runScript(APPLY_FIREWALL_COMMAND, "IPv4")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(APPLY_FIREWALL_COMMAND, "IPv6")).thenReturn(0);
        org.eblocker.server.common.data.wireguard.WireGuardPeer allowed =
                new org.eblocker.server.common.data.wireguard.WireGuardPeer();
        allowed.setId(1);
        allowed.setAllowedIp("10.13.13.2/32");
        allowed.setDeviceId("device:allowed");
        allowed.setAllowLanAccess(true);
        org.eblocker.server.common.data.wireguard.WireGuardPeer denied =
                new org.eblocker.server.common.data.wireguard.WireGuardPeer();
        denied.setId(2);
        denied.setAllowedIp("10.13.13.3/32");
        denied.setDeviceId("device:denied");
        denied.setAllowLanAccess(true);
        org.eblocker.server.common.data.wireguard.WireGuardPeer unbound =
                new org.eblocker.server.common.data.wireguard.WireGuardPeer();
        unbound.setId(3);
        unbound.setAllowedIp("10.13.13.4/32");
        List<org.eblocker.server.common.data.wireguard.WireGuardPeer> allPeers = List.of(allowed, denied, unbound);
        List<org.eblocker.server.common.data.wireguard.WireGuardPeer> authorizedPeers = List.of(allowed, unbound);
        Mockito.when(dataSource.getAll(org.eblocker.server.common.data.wireguard.WireGuardPeer.class))
                .thenReturn(allPeers);
        Mockito.when(dataSource.getAll(org.eblocker.server.common.data.openvpn.OpenVpnClientState.class))
                .thenReturn(java.util.Collections.emptyList());
        Mockito.when(deviceService.getDevices(true)).thenReturn(java.util.Set.of());
        Mockito.when(dataSource.getWireGuardIpv6State()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn("fd12:3456:789a:1::/64");
        org.eblocker.server.http.service.WireGuardAuthorizedRuntimePeerSelector selector =
                Mockito.mock(org.eblocker.server.http.service.WireGuardAuthorizedRuntimePeerSelector.class);
        Mockito.when(selector.select(allPeers)).thenReturn(authorizedPeers);
        networkServices.setWireGuardPeerSelector(selector);
        Mockito.when(firewallConfiguration.enable(Mockito.any(), Mockito.any(), Mockito.any(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any()))
                .thenReturn(true);
        Mockito.when(firewallConfigurationIp6.enable(Mockito.any(), Mockito.any(), Mockito.any(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any(), Mockito.anyBoolean(), Mockito.any()))
                .thenReturn(true);

        Assertions.assertTrue(networkServices.enableFirewall(false, false, false, true, false));

        ArgumentCaptor<java.util.Collection<org.eblocker.server.common.data.wireguard.WireGuardPeer>> peerCaptor =
                ArgumentCaptor.forClass(java.util.Collection.class);
        Mockito.verify(firewallConfiguration).enable(Mockito.anySet(), Mockito.anyCollection(), peerCaptor.capture(),
                Mockito.eq(false), Mockito.eq(false), Mockito.eq(false), Mockito.eq(false),
                Mockito.eq(true), Mockito.eq(false), Mockito.any());
        Assertions.assertEquals(authorizedPeers, new java.util.ArrayList<>(peerCaptor.getValue()));

        ArgumentCaptor<java.util.Collection<org.eblocker.server.common.data.wireguard.WireGuardPeer>> peerCaptorIp6 =
                ArgumentCaptor.forClass(java.util.Collection.class);
        Mockito.verify(firewallConfigurationIp6).enable(Mockito.anySet(), Mockito.anyCollection(),
                peerCaptorIp6.capture(), Mockito.eq(false), Mockito.eq(false), Mockito.eq(false),
                Mockito.eq(false), Mockito.eq(true), Mockito.eq(true), Mockito.eq("fd12:3456:789a:1::/64"),
                Mockito.eq(false), Mockito.any());
        Assertions.assertEquals(authorizedPeers, new java.util.ArrayList<>(peerCaptorIp6.getValue()));
        Assertions.assertFalse(peerCaptor.getValue().contains(denied));
        Assertions.assertFalse(peerCaptorIp6.getValue().contains(denied));
    }

    @Test
    public void testUpdateIp6State() throws IOException, InterruptedException {
        Mockito.when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        Mockito.when(featureToggleRouter.shouldSendRouterAdvertisements()).thenReturn(true);
        Mockito.when(featureToggleRouter.arePrivacyExtensionsEnabled()).thenReturn(false);
        networkServices.updateIp6State();
        Mockito.verify(scriptRunner).runScript(ENABLE_IP6_COMMAND, "true", "false");
    }
}
