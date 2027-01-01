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

import com.google.common.collect.Sets;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.NetworkConfiguration;
import org.eblocker.server.common.data.NetworkStateId;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.DnsServerConfig;
import org.eblocker.server.common.data.dns.EblockerDnsServerState;
import org.eblocker.server.common.data.dns.LocalDnsRecord;
import org.eblocker.server.common.data.dns.NameServer;
import org.eblocker.server.common.data.dns.ResolverConfig;
import org.eblocker.server.common.data.dns.SecureDnsConfig;
import org.eblocker.server.common.network.DhcpBindListener;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.RouterAdvertisementCache;
import org.eblocker.server.common.network.icmpv6.Option;
import org.eblocker.server.common.network.icmpv6.RecursiveDnsServerOption;
import org.eblocker.server.common.network.icmpv6.RouterAdvertisement;
import org.eblocker.server.common.pubsub.Channels;
import org.eblocker.server.common.pubsub.PubSubService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.http.service.WireGuardAuthorizedRuntimePeerSelector;
import org.eblocker.server.common.TestClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

public class EblockerDnsServerTest {
    private final String FLUSH_COMMAND = "unit-test-flush-command";
    private final String UPDATE_COMMAND = "unit-test-update-command";
    private final String DEFAULT_LOCAL_NAMES = "ns.unit.test, unit.test";
    private final String DEFAULT_CUSTOM_NAME_SERVERS = "10.10.10.200, 192.168.3.20";
    private final String DEFAULT_TOR_NAME_SERVERS = "udp:127.0.0.1:9053";
    private final String CONTROL_BAR_HOST_NAME = "controlbar.test-eblocker.com";
    private final Ip4Address CONTROL_BAR_IP_ADDRESS = Ip4Address.parse("222.222.222.222");
    private final String VPN_SUBNET_IP = "10.8.0.0";
    private final String VPN_SUBNET_NETMASK = "255.255.255.0";
    private final Ip4Address LOCAL_VPN_IP = Ip4Address.parse("10.8.0.1");

    private Path eblockerFlagFilePath;
    private TestClock clock;
    private DataSource dataSource;
    private DeviceService deviceService;
    private DhcpBindListener dhcpBindListener;
    private DhcpClientLeaseReader clientLeaseReader;
    private NetworkInterfaceWrapper networkInterfaceWrapper;
    private PubSubService pubSubService;
    private RouterAdvertisementCache routerAdvertisementCache;
    private EblockerDnsServer eblockerDnsServer;
    private EblockerDnsServer.Listener listener;

    private Device device;

    @BeforeEach
    public void setup() throws IOException {
        eblockerFlagFilePath = Files.createTempFile("eblocker-dns", "enabled");
        Files.delete(eblockerFlagFilePath);

        clock = new TestClock(LocalDateTime.of(2019, 3, 13, 13, 38));
        pubSubService = Mockito.mock(PubSubService.class);

        dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.getCurrentNetworkState()).thenReturn(NetworkStateId.EXTERNAL_DHCP);

        device = createDevice("id", "192.168.3.3");
        deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDeviceById(device.getId())).thenReturn(device);

        dhcpBindListener = Mockito.mock(DhcpBindListener.class);

        clientLeaseReader = Mockito.mock(DhcpClientLeaseReader.class);
        Mockito.when(clientLeaseReader.readLease()).thenReturn(
                new DhcpClientLease("eth0",
                        "10.10.10.100",
                        Collections.singletonMap("domain-name-servers", "192.168.3.1, 192.168.3.2, 0.0.0.0")));

        networkInterfaceWrapper = Mockito.mock(NetworkInterfaceWrapper.class);
        Mockito.when(networkInterfaceWrapper.getFirstIPv4Address()).thenReturn(Ip4Address.parse("10.10.10.100"));
        Mockito.when(networkInterfaceWrapper.getVpnIpv4Address()).thenReturn(Ip4Address.parse("10.8.0.1"));

        routerAdvertisementCache = Mockito.mock(RouterAdvertisementCache.class);
        Mockito.when(routerAdvertisementCache.getEntries()).thenReturn(Collections.singletonList(
                createRouterAdvertisementEntry(clock.millis(), 86400, 86400, Ip6Address.parse("fe80::192:168:3:1"))
        ));

        listener = Mockito.mock(EblockerDnsServer.Listener.class);
    }

    @AfterEach
    public void tearDown() throws IOException {
        Files.deleteIfExists(eblockerFlagFilePath);
    }

    @Test
    public void testEnableDefaultConfigCreationDhcp() {
        Mockito.when(dataSource.getCurrentNetworkState()).thenReturn(NetworkStateId.PLUG_AND_PLAY);
        setupDnsServer();

        NetworkConfiguration networkConfiguration = new NetworkConfiguration();
        networkConfiguration.setAutomatic(true);

        eblockerDnsServer.enable(networkConfiguration);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.times(3)).save(captor.capture());

        DnsServerConfig config = filterLast(captor, DnsServerConfig.class);
        Assertions.assertNotNull(config);
        Assertions.assertEquals("dhcp", config.getDefaultResolver());
        Assertions.assertNotNull(config.getResolverConfigs());

        // check custom-resolver
        Assertions.assertNotNull(config.getResolverConfigs().get("custom"));
        Assertions.assertNull(config.getResolverConfigs().get("custom").getOptions().get(ResolverConfig.OPTION_KEY_ORDER));
        Assertions.assertEquals(Arrays.asList(new NameServer(NameServer.Protocol.UDP, IpAddress.parse("10.10.10.200"), 53),
                new NameServer(NameServer.Protocol.UDP, IpAddress.parse("192.168.3.20"), 53)),
                config.getResolverConfigs().get("custom").getNameServers());

        // check tor-resolver
        Assertions.assertNotNull(config.getResolverConfigs().get("tor"));
        Assertions.assertNull(config.getResolverConfigs().get("tor").getOptions().get(ResolverConfig.OPTION_KEY_ORDER));
        Assertions.assertEquals(Arrays.asList(new NameServer(NameServer.Protocol.UDP, IpAddress.parse("127.0.0.1"), 9053)),
                config.getResolverConfigs().get("tor").getNameServers());

        // check dhcp-resolver
        Assertions.assertNotNull(config.getResolverConfigs().get("dhcp"));
        Assertions.assertNull(config.getResolverConfigs().get("dhcp").getOptions().get(ResolverConfig.OPTION_KEY_ORDER));
        Assertions.assertEquals(Arrays.asList(new NameServer(NameServer.Protocol.UDP, IpAddress.parse("192.168.3.1"), 53),
                new NameServer(NameServer.Protocol.UDP, IpAddress.parse("192.168.3.2"), 53)),
                config.getResolverConfigs().get("dhcp").getNameServers());

        // check local entires
        Assertions.assertNotNull(config.getLocalDnsRecords());
        Assertions.assertEquals(3, config.getLocalDnsRecords().size());
        Assertions.assertTrue(config.getLocalDnsRecords().get(0).isBuiltin());
        Assertions.assertFalse(config.getLocalDnsRecords().get(0).isHidden());
        Assertions.assertEquals("ns.unit.test", config.getLocalDnsRecords().get(0).getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), config.getLocalDnsRecords().get(0).getIpAddress());
        Assertions.assertTrue(config.getLocalDnsRecords().get(1).isBuiltin());
        Assertions.assertFalse(config.getLocalDnsRecords().get(1).isHidden());
        Assertions.assertEquals("unit.test", config.getLocalDnsRecords().get(1).getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), config.getLocalDnsRecords().get(1).getIpAddress());
        Assertions.assertTrue(config.getLocalDnsRecords().get(2).isBuiltin());
        Assertions.assertTrue(config.getLocalDnsRecords().get(2).isHidden());
        Assertions.assertEquals(CONTROL_BAR_HOST_NAME, config.getLocalDnsRecords().get(2).getName());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, config.getLocalDnsRecords().get(2).getIpAddress());

        EblockerDnsServerState state = filterLast(captor, EblockerDnsServerState.class);
        Assertions.assertNotNull(state);
        Assertions.assertTrue(state.isEnabled());
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testEnableDefaultConfigCreation() {
        setupDnsServer();

        NetworkConfiguration networkConfiguration = new NetworkConfiguration();
        networkConfiguration.setAutomatic(false);
        networkConfiguration.setNameServerPrimary("10.10.10.10");
        networkConfiguration.setNameServerSecondary("192.168.3.20");
        eblockerDnsServer.enable(networkConfiguration);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.times(3)).save(captor.capture());

        DnsServerConfig config = filterLast(captor, DnsServerConfig.class);
        Assertions.assertNotNull(config);
        Assertions.assertEquals("custom", config.getDefaultResolver());
        Assertions.assertNotNull(config.getResolverConfigs());

        // check custom-resolver
        Assertions.assertNotNull(config.getResolverConfigs().get("custom"));
        Assertions.assertNull(config.getResolverConfigs().get("custom").getOptions().get(ResolverConfig.OPTION_KEY_ORDER));
        Assertions.assertEquals(Arrays.asList(new NameServer(NameServer.Protocol.UDP, IpAddress.parse("10.10.10.10"), 53),
                new NameServer(NameServer.Protocol.UDP, IpAddress.parse("192.168.3.20"), 53)),
                config.getResolverConfigs().get("custom").getNameServers());

        // check tor-resolver
        Assertions.assertNotNull(config.getResolverConfigs().get("tor"));
        Assertions.assertNull(config.getResolverConfigs().get("tor").getOptions().get(ResolverConfig.OPTION_KEY_ORDER));
        Assertions.assertEquals(Arrays.asList(new NameServer(NameServer.Protocol.UDP, IpAddress.parse("127.0.0.1"), 9053)),
                config.getResolverConfigs().get("tor").getNameServers());

        // check dhcp-resolver
        Assertions.assertNull(config.getResolverConfigs().get("dhcp"));

        // check local entries
        Assertions.assertNotNull(config.getLocalDnsRecords());
        Assertions.assertEquals(3, config.getLocalDnsRecords().size());
        Assertions.assertTrue(config.getLocalDnsRecords().get(0).isBuiltin());
        Assertions.assertFalse(config.getLocalDnsRecords().get(0).isHidden());
        Assertions.assertEquals("ns.unit.test", config.getLocalDnsRecords().get(0).getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), config.getLocalDnsRecords().get(0).getIpAddress());
        Assertions.assertTrue(config.getLocalDnsRecords().get(1).isBuiltin());
        Assertions.assertFalse(config.getLocalDnsRecords().get(1).isHidden());
        Assertions.assertEquals("unit.test", config.getLocalDnsRecords().get(1).getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), config.getLocalDnsRecords().get(1).getIpAddress());
        Assertions.assertTrue(config.getLocalDnsRecords().get(2).isBuiltin());
        Assertions.assertTrue(config.getLocalDnsRecords().get(2).isHidden());
        Assertions.assertEquals(CONTROL_BAR_HOST_NAME, config.getLocalDnsRecords().get(2).getName());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, config.getLocalDnsRecords().get(2).getIpAddress());

        EblockerDnsServerState state = filterLast(captor, EblockerDnsServerState.class);
        Assertions.assertTrue(state.isEnabled());
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testEnableDefaultConfigCreationWithMisconfiguredResolvConf() {
        setupDnsServer();

        NetworkConfiguration networkConfiguration = new NetworkConfiguration();
        networkConfiguration.setAutomatic(false);
        networkConfiguration.setNameServerPrimary("127.0.0.1");
        networkConfiguration.setNameServerSecondary("192.168.3.20");
        eblockerDnsServer.enable(networkConfiguration);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.times(3)).save(captor.capture());

        DnsServerConfig config = filterLast(captor, DnsServerConfig.class);
        Assertions.assertNotNull(config);
        Assertions.assertEquals("custom", config.getDefaultResolver());
        Assertions.assertNotNull(config.getResolverConfigs());

        // check custom-resolver
        Assertions.assertNotNull(config.getResolverConfigs().get("custom"));
        Assertions.assertNull(config.getResolverConfigs().get("custom").getOptions().get(ResolverConfig.OPTION_KEY_ORDER));
        Assertions.assertEquals(1, config.getResolverConfigs().get("custom").getNameServers().size());
    }

    @Test
    public void testAlreadyEnabled() {
        // setup currently stored config
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(new DnsServerConfig());

        // setup state mock
        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setEnabled(true);
        state.setResolverByDeviceId(Collections.emptyMap());
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);

        setupDnsServer();
        Mockito.reset(dataSource);

        eblockerDnsServer.enable(new NetworkConfiguration());

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(ArgumentCaptor.class);
        Mockito.verify(dataSource, Mockito.never()).save(captor.capture());
        Mockito.verifyNoInteractions(listener);
    }

    @Test
    public void testEnable() {
        setupDnsServer();
        Mockito.reset(dataSource);

        Assertions.assertFalse(Files.exists(eblockerFlagFilePath));
        eblockerDnsServer.enable(new NetworkConfiguration());

        Assertions.assertTrue(eblockerDnsServer.isEnabled());
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(captor.capture());

        EblockerDnsServerState state = filterLast(captor, EblockerDnsServerState.class);
        Assertions.assertTrue(state.isEnabled());
        Assertions.assertTrue(Files.exists(eblockerFlagFilePath));
        Mockito.verify(listener).onEnable(true);
    }

    @Test
    public void testEnableAutomaticRestoreTor() {
        setupDnsServer();
        Mockito.reset(dataSource);

        // Previously used configuration - resolve via TOR
        DnsServerConfig dnsServerConfig = new DnsServerConfig();
        dnsServerConfig.setDefaultResolver(EblockerDnsServer.RESOLVER_TOR);
        dnsServerConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(dnsServerConfig);

        Assertions.assertFalse(Files.exists(eblockerFlagFilePath));

        NetworkConfiguration networkConfiguration = new NetworkConfiguration();
        networkConfiguration.setAutomatic(true);
        eblockerDnsServer.enable(networkConfiguration);

        Assertions.assertTrue(eblockerDnsServer.isEnabled());
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(captor.capture());

        EblockerDnsServerState state = filterLast(captor, EblockerDnsServerState.class);
        Assertions.assertEquals(EblockerDnsServer.RESOLVER_TOR, ((DnsServerConfig) captor.getValue()).getDefaultResolver());

        // Lease has been read and used to update the config
        Mockito.verify(clientLeaseReader).readLease();
        Assertions.assertTrue(dnsServerConfig.getResolverConfigs().containsKey(EblockerDnsServer.RESOLVER_DHCP));
        ResolverConfig resolverConfig = dnsServerConfig.getResolverConfigs().get(EblockerDnsServer.RESOLVER_DHCP);
        Assertions.assertEquals(2, resolverConfig.getNameServers().size());
        Assertions.assertTrue(resolverConfig.getNameServers()
                .contains(new NameServer(NameServer.Protocol.UDP, Ip4Address.parse("192.168.3.1"), 53)));
        Assertions.assertTrue(resolverConfig.getNameServers()
                .contains(new NameServer(NameServer.Protocol.UDP, Ip4Address.parse("192.168.3.2"), 53)));

        Assertions.assertTrue(state.isEnabled());
        Assertions.assertTrue(Files.exists(eblockerFlagFilePath));
        Mockito.verify(listener).onEnable(true);
    }

    @Test
    public void testEnableManualRestoreTor() {
        setupDnsServer();
        Mockito.reset(dataSource);

        // Previously used configuration - resolve via TOR
        DnsServerConfig dnsServerConfig = new DnsServerConfig();
        dnsServerConfig.setDefaultResolver(EblockerDnsServer.RESOLVER_TOR);
        dnsServerConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(dnsServerConfig);

        Assertions.assertFalse(Files.exists(eblockerFlagFilePath));

        NetworkConfiguration networkConfiguration = new NetworkConfiguration();
        networkConfiguration.setAutomatic(false);
        networkConfiguration.setNameServerPrimary("192.168.3.4");
        networkConfiguration.setNameServerSecondary("192.168.3.5");
        eblockerDnsServer.enable(networkConfiguration);

        Assertions.assertTrue(eblockerDnsServer.isEnabled());
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(captor.capture());

        EblockerDnsServerState state = filterLast(captor, EblockerDnsServerState.class);
        Assertions.assertEquals(EblockerDnsServer.RESOLVER_TOR, ((DnsServerConfig) captor.getValue()).getDefaultResolver());

        // Lease has not been read and not used to update the config
        Mockito.verify(clientLeaseReader, Mockito.never()).readLease();
        Assertions.assertFalse(dnsServerConfig.getResolverConfigs().containsKey(EblockerDnsServer.RESOLVER_DHCP));
        Assertions.assertTrue(dnsServerConfig.getResolverConfigs().containsKey(EblockerDnsServer.RESOLVER_CUSTOM));
        ResolverConfig resolverConfig = dnsServerConfig.getResolverConfigs().get(EblockerDnsServer.RESOLVER_CUSTOM);
        Assertions.assertTrue(resolverConfig.getNameServers()
                .contains(new NameServer(NameServer.Protocol.UDP, Ip4Address.parse("192.168.3.4"), 53)));
        Assertions.assertTrue(resolverConfig.getNameServers()
                .contains(new NameServer(NameServer.Protocol.UDP, Ip4Address.parse("192.168.3.5"), 53)));

        Assertions.assertTrue(state.isEnabled());
        Assertions.assertTrue(Files.exists(eblockerFlagFilePath));
        Mockito.verify(listener).onEnable(true);
    }

    @Test
    public void testDisable() throws IOException {
        // setup currently stored config
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(new DnsServerConfig());

        // setup state mock
        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setEnabled(true);
        state.setResolverByDeviceId(new HashMap<>());
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);

        Files.createFile(eblockerFlagFilePath);
        setupDnsServer();

        eblockerDnsServer.disable();

        Assertions.assertFalse(eblockerDnsServer.isEnabled());
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeast(0)).save(captor.capture());

        EblockerDnsServerState capturedState = filterLast(captor, EblockerDnsServerState.class);
        Assertions.assertNotNull(capturedState);
        Assertions.assertFalse(capturedState.isEnabled());
        Assertions.assertFalse(Files.exists(eblockerFlagFilePath));
        Mockito.verify(listener).onEnable(false);
    }

    @Test
    public void testAlreadyDisabled() {
        setupDnsServer();
        Mockito.reset(dataSource);
        eblockerDnsServer.disable();
        Mockito.verify(dataSource, Mockito.times(0)).save(Mockito.any(EblockerDnsServerState.class));
        Mockito.verifyNoInteractions(listener);
    }

    @Test
    public void testGetUserDnsConfig() {
        // setup mock
        ResolverConfig customConfig = new ResolverConfig();
        customConfig.getOptions().put(ResolverConfig.OPTION_KEY_ORDER, "round_robin");
        customConfig.setNameServers(Arrays.asList(
                new NameServer(NameServer.Protocol.UDP, IpAddress.parse("10.10.10.10"), 53),
                new NameServer(NameServer.Protocol.UDP, IpAddress.parse("192.168.3.20"), 53)));

        ResolverConfig dhcpConfig = new ResolverConfig();
        dhcpConfig.setNameServers(Arrays.asList(
                new NameServer(NameServer.Protocol.UDP, IpAddress.parse("192.168.3.1"), 53),
                new NameServer(NameServer.Protocol.UDP, IpAddress.parse("192.168.3.2"), 53)));

        DnsServerConfig serverConfig = new DnsServerConfig();
        serverConfig.setDefaultResolver("custom");
        serverConfig.setResolverConfigs(new HashMap<>());
        serverConfig.getResolverConfigs().put("custom", customConfig);
        serverConfig.getResolverConfigs().put("dhcp", dhcpConfig);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(serverConfig);

        setupDnsServer();

        // check service returns correct mapping
        DnsResolvers resolvers = eblockerDnsServer.getDnsResolvers();
        Assertions.assertNotNull(resolvers);
        Assertions.assertEquals("custom", resolvers.getDefaultResolver());
        Assertions.assertEquals(Arrays.asList("10.10.10.10", "192.168.3.20"), resolvers.getCustomNameServers());
        Assertions.assertEquals("round_robin", resolvers.getCustomResolverMode());
        Assertions.assertEquals(Arrays.asList("192.168.3.1", "192.168.3.2"), resolvers.getDhcpNameServers());
    }

    @Test
    public void testSaveUserConfig() {
        setupDnsServer();
        Mockito.reset(dataSource);
        Mockito.reset(pubSubService);

        // setup currently stored config
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setResolverConfigs(new HashMap<>());
        storedConfig.getResolverConfigs().put("custom", null);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        // setup config to be saved
        DnsResolvers resolvers = getDhcpResolver();

        // save config
        DnsResolvers savedResolvers = eblockerDnsServer.setDnsResolvers(resolvers);

        // check saved config
        Assertions.assertFalse(resolvers == savedResolvers);
        Assertions.assertEquals(resolvers.getCustomNameServers(), savedResolvers.getCustomNameServers());
        Assertions.assertEquals(resolvers.getCustomResolverMode(), savedResolvers.getCustomResolverMode());
        Assertions.assertEquals(resolvers.getDefaultResolver(), savedResolvers.getDefaultResolver());

        // check eblocker dns config
        ArgumentCaptor<DnsServerConfig> configCaptor = ArgumentCaptor.forClass(DnsServerConfig.class);
        Mockito.verify(dataSource).save(configCaptor.capture());

        DnsServerConfig config = configCaptor.getValue();
        Assertions.assertEquals("dhcp", config.getDefaultResolver());
        Assertions.assertNotNull(config.getResolverConfigs());

        // check dhcp-resolver
        Assertions.assertNull(config.getResolverConfigs().get("dhcp"));

        // check custom-resolver
        Assertions.assertNotNull(config.getResolverConfigs().get("custom"));
        Assertions.assertEquals("random", config.getResolverConfigs().get("custom").getOptions().get(ResolverConfig.OPTION_KEY_ORDER));
        Assertions.assertEquals(Arrays.asList(new NameServer(NameServer.Protocol.UDP, IpAddress.parse("77.88.8.8"), 53),
                new NameServer(NameServer.Protocol.UDP, IpAddress.parse("77.88.8.1"), 53)),
                config.getResolverConfigs().get("custom").getNameServers());

        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testSaveSecureDnsConfig() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        DnsResolvers resolvers = getDhcpResolver();
        resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_SECURE);
        SecureDnsConfig secure = new SecureDnsConfig();
        secure.setTransport("doh");
        secure.setProvider("quad9");
        secure.setValidateDnssec(true);
        resolvers.setSecureDns(secure);

        DnsResolvers saved = eblockerDnsServer.setDnsResolvers(resolvers);
        Assertions.assertEquals(EblockerDnsServer.RESOLVER_SECURE, saved.getDefaultResolver());
        Assertions.assertEquals("doh", saved.getSecureDns().getTransport());
        Assertions.assertEquals("quad9", saved.getSecureDns().getProvider());
        Assertions.assertTrue(saved.getSecureDns().isValidateDnssec());
        ArgumentCaptor<DnsServerConfig> configCaptor = ArgumentCaptor.forClass(DnsServerConfig.class);
        Mockito.verify(dataSource).save(configCaptor.capture());
        Assertions.assertEquals(EblockerDnsServer.RESOLVER_SECURE, configCaptor.getValue().getDefaultResolver());
        Assertions.assertSame(secure, configCaptor.getValue().getSecureDns());
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testRejectInvalidSecureDnsBeforeSaving() {
        setupDnsServer();
        Mockito.reset(dataSource);
        DnsResolvers resolvers = getDhcpResolver();
        resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_SECURE);
        SecureDnsConfig secure = new SecureDnsConfig();
        secure.setTransport("unknown");
        secure.setProvider("quad9");
        resolvers.setSecureDns(secure);

        Assertions.assertThrows(IllegalArgumentException.class, () -> eblockerDnsServer.setDnsResolvers(resolvers));
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(DnsServerConfig.class));
    }

    @Test
    public void testSaveIndependentDotAndDohLists() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        DnsResolvers resolvers = getDhcpResolver();
        resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
        SecureDnsConfig secure = new SecureDnsConfig();
        secure.setDotServers(Arrays.asList("9.9.9.9|dns.quad9.net", "1.1.1.1|cloudflare-dns.com",
                "2620:fe::fe|dns.quad9.net"));
        secure.setDohServers(Arrays.asList("https://9.9.9.9/dns-query|dns.quad9.net",
                "https://1.1.1.1/dns-query|cloudflare-dns.com",
                "https://[2620:fe::fe]/dns-query|dns.quad9.net"));
        secure.setDotMode("round_robin");
        secure.setDohMode("random");
        resolvers.setSecureDns(secure);

        DnsResolvers saved = eblockerDnsServer.setDnsResolvers(resolvers);
        Assertions.assertEquals(EblockerDnsServer.RESOLVER_DOT, saved.getDefaultResolver());
        Assertions.assertEquals(3, saved.getSecureDns().getDotServers().size());
        Assertions.assertEquals(3, saved.getSecureDns().getDohServers().size());
        Assertions.assertEquals("round_robin", saved.getSecureDns().getDotMode());
        Assertions.assertEquals("random", saved.getSecureDns().getDohMode());
        Mockito.verify(dataSource).save(Mockito.any(DnsServerConfig.class));
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testSaveHostnameEncryptedEndpoints() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        DnsResolvers resolvers = getDhcpResolver();
        resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
        SecureDnsConfig secure = new SecureDnsConfig();
        secure.setDotServers(Arrays.asList(
                "suinku6xnj.dns.controld.com|dns.controld.com",
                "dot.example.test",
                "9.9.9.9|dns.quad9.net",
                "2620:fe::fe|dns.quad9.net"));
        secure.setDohServers(Arrays.asList(
                "https://dns.quad9.net/dns-query|dns.quad9.net",
                "https://doh.example.test/dns-query",
                "https://9.9.9.9/dns-query|dns.quad9.net",
                "https://[2620:fe::fe]/dns-query|dns.quad9.net"));
        resolvers.setSecureDns(secure);

        DnsResolvers saved = eblockerDnsServer.setDnsResolvers(resolvers);
        Assertions.assertEquals(EblockerDnsServer.RESOLVER_DOT, saved.getDefaultResolver());
        Assertions.assertEquals(Arrays.asList(
                "suinku6xnj.dns.controld.com|dns.controld.com",
                "dot.example.test",
                "9.9.9.9|dns.quad9.net",
                "2620:fe::fe|dns.quad9.net"), saved.getSecureDns().getDotServers());
        Assertions.assertEquals(Arrays.asList(
                "https://dns.quad9.net/dns-query|dns.quad9.net",
                "https://doh.example.test/dns-query",
                "https://9.9.9.9/dns-query|dns.quad9.net",
                "https://[2620:fe::fe]/dns-query|dns.quad9.net"), saved.getSecureDns().getDohServers());
        Mockito.verify(dataSource).save(Mockito.any(DnsServerConfig.class));
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testSaveIndependentPlainDnssecList() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);
        DnsResolvers resolvers = getDhcpResolver();
        resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_SECURE);
        SecureDnsConfig secure = new SecureDnsConfig();
        secure.setTransport("plain");
        secure.setProvider("quad9");
        secure.setValidateDnssec(true);
        secure.setPlainServers(Arrays.asList("9.9.9.9", "2620:fe::fe"));
        secure.setPlainMode("round_robin");
        resolvers.setSecureDns(secure);

        DnsResolvers saved = eblockerDnsServer.setDnsResolvers(resolvers);
        Assertions.assertEquals(2, saved.getSecureDns().getPlainServers().size());
        Assertions.assertEquals("round_robin", saved.getSecureDns().getPlainMode());
        Mockito.verify(dataSource).save(Mockito.any(DnsServerConfig.class));
    }

    @Test
    public void testRejectInvalidSecureDnsKeepsExistingConfigurationUnchanged() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);

        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setDefaultResolver(EblockerDnsServer.RESOLVER_CUSTOM);
        storedConfig.setResolverConfigs(new HashMap<>());
        ResolverConfig customConfig = new ResolverConfig();
        customConfig.setNameServers(Arrays.asList(new NameServer(NameServer.Protocol.UDP, IpAddress.parse("1.1.1.1"), 53)));
        storedConfig.getResolverConfigs().put(EblockerDnsServer.RESOLVER_CUSTOM, customConfig);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        DnsResolvers invalid = getDhcpResolver();
        invalid.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
        SecureDnsConfig secure = new SecureDnsConfig();
        secure.setDohServers(Arrays.asList("https://127.0.0.1/dns-query|bad name"));
        invalid.setSecureDns(secure);

        Assertions.assertThrows(IllegalArgumentException.class, () -> eblockerDnsServer.setDnsResolvers(invalid));

        Assertions.assertEquals(EblockerDnsServer.RESOLVER_CUSTOM, storedConfig.getDefaultResolver());
        Assertions.assertNull(storedConfig.getSecureDns());
        Assertions.assertEquals(Arrays.asList(new NameServer(NameServer.Protocol.UDP, IpAddress.parse("1.1.1.1"), 53)),
                storedConfig.getResolverConfigs().get(EblockerDnsServer.RESOLVER_CUSTOM).getNameServers());
        DnsResolvers unchanged = eblockerDnsServer.getDnsResolvers();
        Assertions.assertEquals(EblockerDnsServer.RESOLVER_CUSTOM, unchanged.getDefaultResolver());
        Assertions.assertEquals(Arrays.asList("1.1.1.1"), unchanged.getCustomNameServers());
        Assertions.assertNull(unchanged.getSecureDns());
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(DnsServerConfig.class));
        Mockito.verifyNoInteractions(pubSubService);
    }

    @Test
    public void testRejectInvalidEncryptedEndpointBeforeSaving() {
        setupDnsServer();
        Mockito.reset(dataSource);
        DnsResolvers resolvers = getDhcpResolver();
        resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
        SecureDnsConfig secure = new SecureDnsConfig();
        secure.setDohServers(Arrays.asList("https://127.0.0.1/dns-query|bad name"));
        resolvers.setSecureDns(secure);

        Assertions.assertThrows(IllegalArgumentException.class, () -> eblockerDnsServer.setDnsResolvers(resolvers));
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(DnsServerConfig.class));
    }

    @Test
    public void testRejectInvalidSecureDnsConfigurations() {
        setupDnsServer();
        Mockito.reset(dataSource);

        List<java.util.function.Consumer<DnsResolvers>> invalidConfigs = Arrays.asList(
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_SECURE);
                    resolvers.setSecureDns(null);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    resolvers.setSecureDns(null);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
                    resolvers.setSecureDns(null);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_SECURE);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setTransport("doh");
                    secure.setProvider("unknown");
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDotServers(Arrays.asList("9.9.9.9|dns.quad9.net"));
                    secure.setDotMode("invalid");
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDotServers(Arrays.asList("9.9.9.9|dns.quad9.net"));
                    secure.setDotMode(null);
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDotServers(Arrays.asList("999.9.9.9|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDotServers(Arrays.asList("9.9.9.9|dns.quad9.net", "9.9.9.9|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDotServers(Arrays.asList("9.9.9.9|dns.quad9.net", "1.1.1.1|cloudflare-dns.com",
                            "8.8.8.8|dns.google", "8.8.4.4|dns.google", "1.0.0.1|cloudflare-dns.com",
                            "149.112.112.112|dns.quad9.net", "9.9.9.10|dns.quad9.net", "9.9.9.11|dns.quad9.net",
                            "9.9.9.12|dns.quad9.net", "9.9.9.13|dns.quad9.net", "9.9.9.14|dns.quad9.net",
                            "9.9.9.15|dns.quad9.net", "9.9.9.16|dns.quad9.net", "9.9.9.17|dns.quad9.net",
                            "9.9.9.18|dns.quad9.net", "9.9.9.19|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDotServers(Arrays.asList("9.9.9.9|bad name"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDotServers(Arrays.asList("9.9.9.9"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDotServers(Arrays.asList("bad_host|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOT);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDotServers(Arrays.asList("-bad.example|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDohServers(Arrays.asList("https://9.9.9.9/dns-query"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDohServers(Arrays.asList("https://bad_host/dns-query|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDohServers(Arrays.asList("https://dns.quad9.net/other|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDohServers(Arrays.asList("https://dns.quad9.net/dns-query|bad name"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDohServers(Arrays.asList("http://9.9.9.9/dns-query|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDohServers(Arrays.asList("https://9.9.9.9:443/dns-query|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDohServers(Arrays.asList("https://9.9.9.9/other|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setDohServers(Arrays.asList("https://9.9.9.9/dns-query?x=1|dns.quad9.net"));
                    resolvers.setSecureDns(secure);
                },
                resolvers -> {
                    resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_SECURE);
                    SecureDnsConfig secure = new SecureDnsConfig();
                    secure.setTransport("plain");
                    secure.setProvider("quad9");
                    secure.setPlainServers(Arrays.asList("2620:fe::fe", "2620:FE::FE"));
                    resolvers.setSecureDns(secure);
                }
        );

        for (int i = 0; i < invalidConfigs.size(); ++i) {
            DnsResolvers resolvers = getDhcpResolver();
            invalidConfigs.get(i).accept(resolvers);
            int index = i;
            Assertions.assertThrows(IllegalArgumentException.class, () -> eblockerDnsServer.setDnsResolvers(resolvers),
                    "Configuration " + index + " should be rejected");
        }
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(DnsServerConfig.class));
    }

    @Test
    public void testLegacySecureDnsConfigRemainsReadableAndValid() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        SecureDnsConfig legacy = new SecureDnsConfig();
        legacy.setTransport("doh");
        legacy.setProvider("cloudflare");
        legacy.setValidateDnssec(true);
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setDefaultResolver(EblockerDnsServer.RESOLVER_SECURE);
        storedConfig.setSecureDns(legacy);
        storedConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        DnsResolvers loaded = eblockerDnsServer.getDnsResolvers();
        Assertions.assertEquals(EblockerDnsServer.RESOLVER_SECURE, loaded.getDefaultResolver());
        Assertions.assertSame(legacy, loaded.getSecureDns());
        Assertions.assertTrue(loaded.getSecureDns().isValidateDnssec());
        Assertions.assertTrue(loaded.getSecureDns().getDotServers().isEmpty());

        DnsResolvers saved = eblockerDnsServer.setDnsResolvers(loaded);
        Assertions.assertEquals("doh", saved.getSecureDns().getTransport());
        Assertions.assertEquals("cloudflare", saved.getSecureDns().getProvider());
        Mockito.verify(dataSource).save(storedConfig);
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testExistingResolverConfigWithoutSecureDnsStaysCompatible() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setDefaultResolver("custom");
        storedConfig.setResolverConfigs(new HashMap<>());
        storedConfig.getResolverConfigs().put("custom", null);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        DnsResolvers resolvers = getDhcpResolver();
        DnsResolvers saved = eblockerDnsServer.setDnsResolvers(resolvers);
        Assertions.assertEquals("dhcp", saved.getDefaultResolver());
        Assertions.assertNull(saved.getSecureDns());
        Assertions.assertEquals(Arrays.asList("77.88.8.8", "77.88.8.1"), saved.getCustomNameServers());
        Assertions.assertEquals("random", saved.getCustomResolverMode());
        Assertions.assertNull(storedConfig.getSecureDns());
        Mockito.verify(dataSource).save(storedConfig);
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testSaveIPv6SecureEndpoints() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);
        DnsResolvers resolvers = getDhcpResolver();
        resolvers.setDefaultResolver(EblockerDnsServer.RESOLVER_DOH);
        SecureDnsConfig secure = new SecureDnsConfig();
        secure.setPlainServers(Arrays.asList("2620:fe::fe", "149.112.112.112"));
        secure.setDotServers(Arrays.asList("2620:fe::fe|dns.quad9.net", "9.9.9.9|dns.quad9.net"));
        secure.setDohServers(Arrays.asList("https://[2620:fe::fe]/dns-query|dns.quad9.net",
                "https://149.112.112.112/dns-query|dns.quad9.net"));
        secure.setPlainMode("random");
        secure.setDotMode("round_robin");
        secure.setDohMode("default");
        secure.setValidateDnssec(true);
        resolvers.setSecureDns(secure);

        DnsResolvers saved = eblockerDnsServer.setDnsResolvers(resolvers);
        Assertions.assertEquals(EblockerDnsServer.RESOLVER_DOH, saved.getDefaultResolver());
        Assertions.assertEquals(2, saved.getSecureDns().getPlainServers().size());
        Assertions.assertEquals(2, saved.getSecureDns().getDotServers().size());
        Assertions.assertEquals(2, saved.getSecureDns().getDohServers().size());
        Assertions.assertTrue(saved.getSecureDns().isValidateDnssec());
        Mockito.verify(dataSource).save(storedConfig);
    }

    private DnsResolvers getDhcpResolver() {
        DnsResolvers resolvers = new DnsResolvers();
        resolvers.setCustomNameServers(Arrays.asList("77.88.8.8", "77.88.8.1"));
        resolvers.setCustomResolverMode("random");
        resolvers.setDefaultResolver("dhcp");
        resolvers.setDhcpNameServers(Arrays.asList("8.8.8.8", "8.8.4.4"));
        return resolvers;
    }

    @Test
    public void testGetLocalRecords() {
        // setup mock
        Map<String, LocalDnsRecord> mockLocalRecordByName = new HashMap<>();
        mockLocalRecordByName.put("ns.eblocker", new LocalDnsRecord("ns.eblocker", false, false, Ip4Address.parse("10.10.10.100"), null, LOCAL_VPN_IP, null));
        mockLocalRecordByName.put("random-device", new LocalDnsRecord("random-device", false, false, Ip4Address.parse("10.10.10.200"), null, null, null));

        DnsServerConfig serverConfig = new DnsServerConfig();
        serverConfig.setLocalDnsRecords(new ArrayList<>(mockLocalRecordByName.values()));
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(serverConfig);

        eblockerDnsServer = new EblockerDnsServer(
                FLUSH_COMMAND,
                UPDATE_COMMAND,
                DEFAULT_CUSTOM_NAME_SERVERS,
                "",
                DEFAULT_TOR_NAME_SERVERS,
                eblockerFlagFilePath.toString(),
                CONTROL_BAR_HOST_NAME,
                CONTROL_BAR_IP_ADDRESS,
                VPN_SUBNET_IP,
                VPN_SUBNET_NETMASK,
                clock,
                dataSource,
                deviceService,
                dhcpBindListener,
                clientLeaseReader,
                networkInterfaceWrapper,
                pubSubService,
                routerAdvertisementCache);

        eblockerDnsServer.init();

        List<LocalDnsRecord> localRecords = eblockerDnsServer.getLocalDnsRecords();

        Assertions.assertNotNull(localRecords);
        Assertions.assertEquals(mockLocalRecordByName.size() + 1, localRecords.size());
        Map<String, LocalDnsRecord> recordsByName = localRecords.stream().collect(Collectors.toMap(LocalDnsRecord::getName, Function.identity()));
        Assertions.assertNotNull(recordsByName.get(CONTROL_BAR_HOST_NAME));
        Assertions.assertEquals(CONTROL_BAR_HOST_NAME, recordsByName.get(CONTROL_BAR_HOST_NAME).getName());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, recordsByName.get(CONTROL_BAR_HOST_NAME).getIpAddress());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, recordsByName.get(CONTROL_BAR_HOST_NAME).getVpnIpAddress());
        Assertions.assertTrue(recordsByName.get(CONTROL_BAR_HOST_NAME).isBuiltin());
        Assertions.assertTrue(recordsByName.get(CONTROL_BAR_HOST_NAME).isHidden());
        for (Map.Entry<String, LocalDnsRecord> e : mockLocalRecordByName.entrySet()) {
            Assertions.assertNotNull(recordsByName.get(e.getKey()));
            Assertions.assertEquals(e.getValue().isBuiltin(), recordsByName.get(e.getKey()).isBuiltin());
            Assertions.assertEquals(e.getValue().isHidden(), recordsByName.get(e.getKey()).isHidden());
            Assertions.assertEquals(e.getValue().getIpAddress(), recordsByName.get(e.getKey()).getIpAddress());
            Assertions.assertEquals(e.getValue().getName(), recordsByName.get(e.getKey()).getName());
        }
    }

    @Test
    public void testSetLocalRecords() {
        setupDnsServer();
        Mockito.reset(dataSource);
        Mockito.reset(pubSubService);

        // setup currently stored config
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setLocalDnsRecords(Arrays.asList(
                new LocalDnsRecord("ns.unit.test", true, false, Ip4Address.parse("10.10.10.100"), null, null, null),
                new LocalDnsRecord("random.device", false, false, Ip4Address.parse("10.10.10.200"), null, null, null),
                new LocalDnsRecord("unit.test", true, false, Ip4Address.parse("10.10.10.100"), null, null, null),
                new LocalDnsRecord("must.be.deleted", false, false, Ip4Address.parse("4.3.2.1"), null, null, null)));
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        // setup config to be saved
        List<LocalDnsRecord> localRecords = Arrays.asList(
                new LocalDnsRecord("ns.unit.test", true, false, Ip4Address.parse("10.10.10.99"), null, null, null),
                new LocalDnsRecord("random.device", false, false, Ip4Address.parse("10.10.10.201"), null, null, null),
                new LocalDnsRecord(CONTROL_BAR_HOST_NAME, false, false, Ip4Address.parse("1.2.3.4"), null, LOCAL_VPN_IP, null));

        // save config
        eblockerDnsServer.setLocalDnsRecords(localRecords);

        // check eblocker dns config
        ArgumentCaptor<DnsServerConfig> configCaptor = ArgumentCaptor.forClass(DnsServerConfig.class);
        Mockito.verify(dataSource).save(configCaptor.capture());

        DnsServerConfig config = configCaptor.getValue();
        Assertions.assertNotNull(config.getLocalDnsRecords());
        Assertions.assertEquals(4, config.getLocalDnsRecords().size());

        Map<String, LocalDnsRecord> recordsByName = config.getLocalDnsRecords().stream()
                .collect(Collectors.toMap(LocalDnsRecord::getName, Function.identity()));
        // record altered in user config but must still be unmodified
        Assertions.assertNotNull(recordsByName.get("ns.unit.test"));
        Assertions.assertTrue(recordsByName.get("ns.unit.test").isBuiltin());
        Assertions.assertFalse(recordsByName.get("ns.unit.test").isHidden());
        Assertions.assertEquals("ns.unit.test", recordsByName.get("ns.unit.test").getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), recordsByName.get("ns.unit.test").getIpAddress());

        // record was missing from user config but must still be there
        Assertions.assertNotNull(recordsByName.get("unit.test"));
        Assertions.assertTrue(recordsByName.get("unit.test").isBuiltin());
        Assertions.assertFalse(recordsByName.get("unit.test").isHidden());
        Assertions.assertEquals("unit.test", recordsByName.get("unit.test").getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), recordsByName.get("unit.test").getIpAddress());

        // device
        Assertions.assertNotNull(recordsByName.get("random.device"));
        Assertions.assertFalse(recordsByName.get("random.device").isBuiltin());
        Assertions.assertFalse(recordsByName.get("random.device").isHidden());
        Assertions.assertEquals("random.device", recordsByName.get("random.device").getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.201"), recordsByName.get("random.device").getIpAddress());

        // controlbar
        Assertions.assertNotNull(recordsByName.get(CONTROL_BAR_HOST_NAME));
        Assertions.assertTrue(recordsByName.get(CONTROL_BAR_HOST_NAME).isBuiltin());
        Assertions.assertTrue(recordsByName.get(CONTROL_BAR_HOST_NAME).isHidden());
        Assertions.assertEquals(CONTROL_BAR_HOST_NAME, recordsByName.get(CONTROL_BAR_HOST_NAME).getName());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, recordsByName.get(CONTROL_BAR_HOST_NAME).getIpAddress());

        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testRefreshLocalRecords() {
        setupDnsServer();
        Mockito.reset(dataSource);
        Mockito.reset(pubSubService);

        // remove vpn address
        Mockito.when(networkInterfaceWrapper.getVpnIpv4Address()).thenReturn(null);
        eblockerDnsServer.refreshLocalDnsRecords();

        // get saved config
        ArgumentCaptor<DnsServerConfig> configCaptor = ArgumentCaptor.forClass(DnsServerConfig.class);
        Mockito.verify(dataSource).save(configCaptor.capture());

        // validate config
        DnsServerConfig config = configCaptor.getValue();
        List<LocalDnsRecord> records = config.getLocalDnsRecords().stream().sorted(Comparator.comparing(LocalDnsRecord::getName)).collect(Collectors.toList());
        Assertions.assertNotNull(records);
        Assertions.assertEquals(3, records.size());
        Assertions.assertEquals(CONTROL_BAR_HOST_NAME, records.get(0).getName());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, records.get(0).getIpAddress());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, records.get(0).getVpnIpAddress());
        Assertions.assertEquals("ns.unit.test", records.get(1).getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), records.get(1).getIpAddress());
        Assertions.assertNull(records.get(1).getVpnIpAddress());
        Assertions.assertEquals("unit.test", records.get(2).getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), records.get(2).getIpAddress());
        Assertions.assertNull(records.get(2).getVpnIpAddress());

        // re-add vpn address
        Mockito.when(networkInterfaceWrapper.getVpnIpv4Address()).thenReturn(Ip4Address.parse("10.8.0.1"));
        eblockerDnsServer.refreshLocalDnsRecords();

        // validate config
        Mockito.verify(dataSource, Mockito.times(2)).save(configCaptor.capture());
        config = configCaptor.getValue();
        records = config.getLocalDnsRecords().stream().sorted(Comparator.comparing(LocalDnsRecord::getName)).collect(Collectors.toList());
        Assertions.assertNotNull(records);
        Assertions.assertEquals(3, records.size());
        Assertions.assertEquals(CONTROL_BAR_HOST_NAME, records.get(0).getName());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, records.get(0).getIpAddress());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, records.get(0).getVpnIpAddress());
        Assertions.assertEquals("ns.unit.test", records.get(1).getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), records.get(1).getIpAddress());
        Assertions.assertEquals(Ip4Address.parse("10.8.0.1"), records.get(1).getVpnIpAddress());
        Assertions.assertEquals("unit.test", records.get(2).getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), records.get(2).getIpAddress());
        Assertions.assertEquals(Ip4Address.parse("10.8.0.1"), records.get(2).getVpnIpAddress());
    }

    // EB1-783
    @Test
    public void testBuiltinLocalRecordsUpdate() {
        // setup currently stored config
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setLocalDnsRecords(Arrays.asList(
                new LocalDnsRecord("obsolete.test", true, false, Ip4Address.parse("10.10.10.100"), null, null, null),
                new LocalDnsRecord("random.device", false, false, Ip4Address.parse("10.10.10.200"), null, null, null),
                new LocalDnsRecord("unit.test", true, false, Ip4Address.parse("10.10.10.100"), null, null, null)));
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        // init dns server
        setupDnsServer();

        // check fixed local entries have been added / updated
        // captor forClass is just syntactic sugar and does not ensure only instances of class are actually captured :(
        ArgumentCaptor<Object> configCaptor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(configCaptor.capture());

        Optional<DnsServerConfig> configOptional = configCaptor.getAllValues().stream()
                .filter(o -> o instanceof DnsServerConfig).map(o -> (DnsServerConfig) o).findFirst();
        Assertions.assertTrue(configOptional.isPresent());
        DnsServerConfig config = configOptional.get();
        Assertions.assertNotNull(config.getLocalDnsRecords());
        Assertions.assertEquals(4, config.getLocalDnsRecords().size());

        Map<String, LocalDnsRecord> recordsByName = config.getLocalDnsRecords().stream()
                .collect(Collectors.toMap(LocalDnsRecord::getName, Function.identity()));
        // check new record has been inserted
        Assertions.assertNotNull(recordsByName.get("ns.unit.test"));
        Assertions.assertTrue(recordsByName.get("ns.unit.test").isBuiltin());
        Assertions.assertFalse(recordsByName.get("ns.unit.test").isHidden());
        Assertions.assertEquals("ns.unit.test", recordsByName.get("ns.unit.test").getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), recordsByName.get("ns.unit.test").getIpAddress());

        // check second fixed entry is there
        Assertions.assertNotNull(recordsByName.get("unit.test"));
        Assertions.assertTrue(recordsByName.get("unit.test").isBuiltin());
        Assertions.assertFalse(recordsByName.get("unit.test").isHidden());
        Assertions.assertEquals("unit.test", recordsByName.get("unit.test").getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.100"), recordsByName.get("unit.test").getIpAddress());

        // check control entry is there
        Assertions.assertNotNull(recordsByName.get(CONTROL_BAR_HOST_NAME));
        Assertions.assertTrue(recordsByName.get(CONTROL_BAR_HOST_NAME).isBuiltin());
        Assertions.assertTrue(recordsByName.get(CONTROL_BAR_HOST_NAME).isHidden());
        Assertions.assertEquals(CONTROL_BAR_HOST_NAME, recordsByName.get(CONTROL_BAR_HOST_NAME).getName());
        Assertions.assertEquals(CONTROL_BAR_IP_ADDRESS, recordsByName.get(CONTROL_BAR_HOST_NAME).getIpAddress());

        // user supplied entry has not been modified
        Assertions.assertNotNull(recordsByName.get("random.device"));
        Assertions.assertFalse(recordsByName.get("random.device").isBuiltin());
        Assertions.assertFalse(recordsByName.get("random.device").isHidden());
        Assertions.assertEquals("random.device", recordsByName.get("random.device").getName());
        Assertions.assertEquals(Ip4Address.parse("10.10.10.200"), recordsByName.get("random.device").getIpAddress());
    }

    @Test
    public void testUpdateDhcpNameServersOnInit() {
        Mockito.when(dataSource.getCurrentNetworkState()).thenReturn(NetworkStateId.PLUG_AND_PLAY);

        // mock existing config
        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigs(new HashMap<>());
        config.setResolverConfigNameByIp(Collections.emptyMap());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setResolverByDeviceId(Collections.emptyMap());
        state.setEnabled(true);
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);

        setupDnsServer();

        Mockito.verify(clientLeaseReader).readLease();
        Mockito.verify(dataSource, Mockito.times(2)).save(config);

        Assertions.assertNotNull(config.getResolverConfigs());
        Assertions.assertNotNull(config.getResolverConfigs().get("dhcp"));
        Assertions.assertEquals(3, config.getResolverConfigs().get("dhcp").getNameServers().size());
        Assertions.assertEquals(IpAddress.parse("192.168.3.1"), config.getResolverConfigs().get("dhcp").getNameServers().get(0).getAddress());
        Assertions.assertEquals(IpAddress.parse("192.168.3.2"), config.getResolverConfigs().get("dhcp").getNameServers().get(1).getAddress());
        Assertions.assertEquals(IpAddress.parse("fe80::192:168:3:1"), config.getResolverConfigs().get("dhcp").getNameServers().get(2).getAddress());
    }

    @Test
    public void testUpdateDhcpNameServers() {
        Mockito.when(dataSource.getCurrentNetworkState()).thenReturn(NetworkStateId.PLUG_AND_PLAY);

        // mock existing config
        DnsServerConfig mockConfig = new DnsServerConfig();
        mockConfig.setResolverConfigs(new HashMap<>());
        mockConfig.setResolverConfigNameByIp(Collections.emptyMap());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(mockConfig);

        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setResolverByDeviceId(Collections.emptyMap());
        state.setEnabled(true);
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);
        setupDnsServer();

        Mockito.reset(dataSource);
        Mockito.reset(pubSubService);

        // setup currently stored config
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        // call dhcp bind listener callback
        ArgumentCaptor<DhcpBindListener.Listener> listenerCaptor = ArgumentCaptor.forClass(DhcpBindListener.Listener.class);
        Mockito.verify(dhcpBindListener).addListener(listenerCaptor.capture());
        listenerCaptor.getValue().updateDhcpNameServers(Arrays.asList("77.88.8.8", "77.88.8.1"));

        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);

        ArgumentCaptor<DnsServerConfig> configCaptor = ArgumentCaptor.forClass(DnsServerConfig.class);
        Mockito.verify(dataSource).save(configCaptor.capture());
        DnsServerConfig config = configCaptor.getValue();

        Assertions.assertNotNull(config.getResolverConfigs().get("dhcp"));
        Assertions.assertEquals(
                Arrays.asList(
                        new NameServer(NameServer.Protocol.UDP, IpAddress.parse("77.88.8.8"), 53),
                        new NameServer(NameServer.Protocol.UDP, IpAddress.parse("77.88.8.1"), 53),
                        new NameServer(NameServer.Protocol.UDP, IpAddress.parse("fe80::192:168:3:1"), 53)),
                config.getResolverConfigs().get("dhcp").getNameServers());
    }

    @Test
    public void testUpdateRouterAdvertisedNameServers() {
        Mockito.when(dataSource.getCurrentNetworkState()).thenReturn(NetworkStateId.PLUG_AND_PLAY);

        // mock existing config
        DnsServerConfig mockConfig = new DnsServerConfig();
        mockConfig.setResolverConfigs(new HashMap<>());
        mockConfig.setResolverConfigNameByIp(Collections.emptyMap());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(mockConfig);

        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setResolverByDeviceId(Collections.emptyMap());
        state.setEnabled(true);
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);
        setupDnsServer();

        Mockito.reset(dataSource);
        Mockito.reset(pubSubService);

        // setup currently stored config
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setResolverConfigs(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        // call router advertisement listener callback
        ArgumentCaptor<RouterAdvertisementCache.Listener> listenerCaptor = ArgumentCaptor.forClass(RouterAdvertisementCache.Listener.class);
        Mockito.verify(routerAdvertisementCache).addListener(listenerCaptor.capture());
        long lastUpdate = clock.instant().minusSeconds(1000).toEpochMilli();
        listenerCaptor.getValue().onUpdate(Arrays.asList(
                createRouterAdvertisementEntry(lastUpdate, 2000, 5000, Ip6Address.parse("2001:4860:4802:32::a"), Ip6Address.parse("2001:4860:4802:34::a")),
                createRouterAdvertisementEntry(lastUpdate, 2000, 500, Ip6Address.parse("2001:4860:4802:36::a"), Ip6Address.parse("2001:4860:4802:38::a")),
                createRouterAdvertisementEntry(lastUpdate, 2000, 5000)
        ));

        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);

        ArgumentCaptor<DnsServerConfig> configCaptor = ArgumentCaptor.forClass(DnsServerConfig.class);
        Mockito.verify(dataSource).save(configCaptor.capture());
        DnsServerConfig config = configCaptor.getValue();

        Assertions.assertNotNull(config.getResolverConfigs().get("dhcp"));
        Assertions.assertEquals(
                Arrays.asList(
                        new NameServer(NameServer.Protocol.UDP, IpAddress.parse("192.168.3.1"), 53),
                        new NameServer(NameServer.Protocol.UDP, IpAddress.parse("192.168.3.2"), 53),
                        new NameServer(NameServer.Protocol.UDP, Ip6Address.parse("2001:4860:4802:32::a"), 53),
                        new NameServer(NameServer.Protocol.UDP, Ip6Address.parse("2001:4860:4802:34::a"), 53)),
                config.getResolverConfigs().get("dhcp").getNameServers());
    }


    @Test
    public void testWireGuardPeersRegisterIpv4Ipv6ResolverAndFilteredSetMapping() {
        WireGuardPeer bound = new WireGuardPeer();
        bound.setId(1);
        bound.setDeviceId("id");
        bound.setAllowedIp("10.13.13.2/32");
        bound.setAllowedIp6("fd12:3456:789a:1::2/128");
        WireGuardPeer unbound = new WireGuardPeer();
        unbound.setId(2);
        unbound.setAllowedIp("10.13.13.3/32");
        unbound.setAllowedIp6("fd12:3456:789a:1::3/128");
        WireGuardPeer invalid = new WireGuardPeer();
        invalid.setId(3);
        invalid.setAllowedIp("not-an-address");
        invalid.setAllowedIp6("garbage");
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(bound, unbound, invalid));
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6State()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn("fd12:3456:789a:1::/64");
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setFilteredPeers(Collections.emptySet());
        storedConfig.setFilteredPeerDefaultAllow(Collections.emptySet());
        storedConfig.setResolverConfigs(new HashMap<>());
        storedConfig.setResolverConfigNameByIp(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        eblockerDnsServer.addVpnResolver(9, List.of("10.0.0.53"), "10.13.13.1");
        eblockerDnsServer.useVpnResolver(device, 9);
        eblockerDnsServer.setFilteredPeers(Set.of(IpAddress.parse("192.168.3.3")), Collections.emptySet());

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(captor.capture());
        DnsServerConfig config = filterLast(captor, DnsServerConfig.class);
        Assertions.assertEquals("vpn-9", config.getResolverConfigNameByIp().get("192.168.3.3"));
        Assertions.assertEquals("vpn-9", config.getResolverConfigNameByIp().get("10.13.13.2"));
        Assertions.assertEquals("vpn-9", config.getResolverConfigNameByIp().get("fd12:3456:789a:1::2"));
        Assertions.assertNull(config.getResolverConfigNameByIp().get("10.13.13.3"));
        Assertions.assertNull(config.getResolverConfigNameByIp().get("fd12:3456:789a:1::3"));
        Assertions.assertTrue(config.getFilteredPeers().contains("10.13.13.2"));
        Assertions.assertTrue(config.getFilteredPeers().contains("fd12:3456:789a:1::2"));
        Assertions.assertTrue(config.getFilteredPeersDefaultAllow().contains("10.13.13.3"));
        Assertions.assertTrue(config.getFilteredPeersDefaultAllow().contains("fd12:3456:789a:1::3"));
        Assertions.assertFalse(config.getFilteredPeers().contains("not-an-address"));
        Assertions.assertFalse(config.getFilteredPeersDefaultAllow().contains("garbage"));

        WireGuardPeer unboundNew = new WireGuardPeer();
        unboundNew.setId(4);
        unboundNew.setAllowedIp("10.13.13.4/32");
        unboundNew.setAllowedIp6("fd12:3456:789a:1::4/128");
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(bound, unboundNew));
        eblockerDnsServer.refreshWireGuardDnsState();
        DnsServerConfig refreshed = filterLast(captor, DnsServerConfig.class);
        Assertions.assertTrue(refreshed.getFilteredPeersDefaultAllow().contains("10.13.13.4"));
        Assertions.assertTrue(refreshed.getFilteredPeersDefaultAllow().contains("fd12:3456:789a:1::4"));
        Assertions.assertFalse(refreshed.getFilteredPeersDefaultAllow().contains("10.13.13.3"));
    }

    @Test
    public void testSetFilteredPeers() {
        setupDnsServer();
        Mockito.reset(dataSource);
        Mockito.reset(pubSubService);

        // setup currently stored config
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setFilteredPeers(Collections.emptySet());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        Set<IpAddress> filteredPeers = Sets.newHashSet(IpAddress.parse("192.168.9.9"), IpAddress.parse("192.168.9.10"));
        Set<IpAddress> filteredPeerDefaultAllow = Sets.newHashSet(IpAddress.parse("192.168.9.11"));
        eblockerDnsServer.setFilteredPeers(filteredPeers, filteredPeerDefaultAllow);

        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);

        ArgumentCaptor<DnsServerConfig> configCaptor = ArgumentCaptor.forClass(DnsServerConfig.class);
        Mockito.verify(dataSource).save(configCaptor.capture());
        DnsServerConfig config = configCaptor.getValue();
        Assertions.assertEquals(filteredPeers.stream().map(IpAddress::toString).collect(Collectors.toSet()), config.getFilteredPeers());
        Assertions.assertEquals(filteredPeerDefaultAllow.stream().map(IpAddress::toString).collect(Collectors.toSet()), config.getFilteredPeersDefaultAllow());
    }

    @Test
    public void testSetFilteredPeersNoChange() {
        setupDnsServer();
        Mockito.reset(dataSource);
        Mockito.reset(pubSubService);

        // setup currently stored config
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setFilteredPeers(Sets.newHashSet("192.168.9.9", "192.168.9.10"));
        storedConfig.setFilteredPeerDefaultAllow(Sets.newHashSet("192.168.9.11", "192.168.9.12"));
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        eblockerDnsServer.setFilteredPeers(Sets.newHashSet(IpAddress.parse("192.168.9.10"), IpAddress.parse("192.168.9.9")),
                Sets.newHashSet(IpAddress.parse("192.168.9.12"), IpAddress.parse("192.168.9.11")));

        Mockito.verify(pubSubService, Mockito.never()).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
        Mockito.verify(dataSource, Mockito.never()).save(DnsServerConfig.class);
    }

    @Test
    public void testFlushCache() {
        setupDnsServer();
        eblockerDnsServer.flushCache();
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, FLUSH_COMMAND);
    }

    @Test
    public void testAddVpnResolver() {
        setupDnsServer();
        Mockito.reset(dataSource);

        eblockerDnsServer.addVpnResolver(5, Arrays.asList("62.22.22.22", "62.22.22.20"), "10.10.10.10");

        ArgumentCaptor<DnsServerConfig> captor = ArgumentCaptor.forClass(DnsServerConfig.class);
        Mockito.verify(dataSource).save(captor.capture());
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);

        DnsServerConfig config = captor.getValue();
        Assertions.assertNotNull(config.getResolverConfigs().containsKey("vpn-5"));
        Assertions.assertEquals(2, config.getResolverConfigs().get("vpn-5").getNameServers().size());
        Assertions.assertEquals(IpAddress.parse("62.22.22.22"), config.getResolverConfigs().get("vpn-5").getNameServers().get(0).getAddress());
        Assertions.assertEquals(IpAddress.parse("62.22.22.20"), config.getResolverConfigs().get("vpn-5").getNameServers().get(1).getAddress());
        Assertions.assertNotNull(config.getResolverConfigs().get("vpn-5").getOptions());
        Assertions.assertEquals("10.10.10.10", config.getResolverConfigs().get("vpn-5").getOptions().get("bind_host"));
    }

    @Test
    public void testRemoveVpnResolver() {
        setupDnsServer();

        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigs(new HashMap<>());
        config.getResolverConfigs().put("vpn-5", new ResolverConfig());
        config.setResolverConfigNameByIp(new HashMap<>());
        config.getResolverConfigNameByIp().put("192.168.1.252", "vpn-5");
        config.getResolverConfigNameByIp().put("192.168.1.253", "vpn-5");
        config.getResolverConfigNameByIp().put("192.168.1.254", "tor");
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        eblockerDnsServer.removeVpnResolver(5);

        Mockito.verify(dataSource).save(config);
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
        Assertions.assertNull(config.getResolverConfigs().get("vpn-5"));
        Assertions.assertEquals(1, config.getResolverConfigNameByIp().size());
        Assertions.assertNull(config.getResolverConfigNameByIp().get("192.168.1.252"));
        Assertions.assertNull(config.getResolverConfigNameByIp().get("192.168.1.253"));
    }

    @Test
    public void useVpnResolver() {
        setupDnsServer();

        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigs(new HashMap<>());
        config.getResolverConfigs().put("vpn-5", new ResolverConfig());
        config.setResolverConfigNameByIp(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        eblockerDnsServer.useVpnResolver(device, 5);

        Mockito.verify(dataSource).save(config);
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
        Assertions.assertEquals("vpn-5", config.getResolverConfigNameByIp().get("192.168.3.3"));
    }

    @Test
    public void testUseTorResolver() {
        setupDnsServer();

        // setup mock config
        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigNameByIp(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        // set resolver
        eblockerDnsServer.useTorResolver(device);

        // check resolver has been configured
        Mockito.verify(dataSource).save(config);
        Assertions.assertEquals("tor", config.getResolverConfigNameByIp().get("192.168.3.3"));
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testStrictTorBlockedIpsUpdatePublishAndClear() {
        setupDnsServer();
        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigNameByIp(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        eblockerDnsServer.setStrictTorBlockedIps(List.of("2001:db8::1", "192.168.3.3", " "));
        Mockito.verify(dataSource).save(config);
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
        Assertions.assertEquals(List.of("192.168.3.3", "2001:db8::1"), config.getStrictTorBlockedIps());
        Assertions.assertEquals(List.of("192.168.3.3", "2001:db8::1"), eblockerDnsServer.getStrictTorBlockedIps());

        // Re-applying the same blocked IPs does not publish again.
        Mockito.clearInvocations(dataSource, pubSubService);
        eblockerDnsServer.setStrictTorBlockedIps(List.of("192.168.3.3", "2001:db8::1"));
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(DnsServerConfig.class));
        Mockito.verify(pubSubService, Mockito.never()).publish(Mockito.anyString(), Mockito.anyString());

        // Clearing the list publishes an empty list for ACTIVE state.
        eblockerDnsServer.setStrictTorBlockedIps(Collections.emptyList());
        Mockito.verify(dataSource).save(config);
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
        Assertions.assertTrue(config.getStrictTorBlockedIps().isEmpty());
    }

    @Test
    public void testUseDefaultResolver() {
        setupDnsServer();

        // setup mock config
        DnsServerConfig config = new DnsServerConfig();
        Map<String, String> configNameByIp = new HashMap<>();
        configNameByIp.put("10.10.10.10", "tor");
        config.setResolverConfigNameByIp(configNameByIp);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        // set resolver
        eblockerDnsServer.useDefaultResolver(device);

        // check resolver has been configured
        Mockito.verify(dataSource).save(config);
        Assertions.assertNull(config.getResolverConfigNameByIp().get("192.168.3.3"));
        Mockito.verify(pubSubService).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testGetCustomNameServers() {
        setupDnsServer();

        List<String> nameServers = Arrays.asList("192.168.3.3", "192.168.3.4");
        DnsServerConfig config = createDnsServerConfig("custom", nameServers);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        Assertions.assertEquals(nameServers, eblockerDnsServer.getCustomNameServers());
    }

    @Test
    public void testGetCustomNameServersWithoutConfiguration() {
        eblockerDnsServer = new EblockerDnsServer(
                FLUSH_COMMAND,
                UPDATE_COMMAND,
                DEFAULT_CUSTOM_NAME_SERVERS,
                DEFAULT_LOCAL_NAMES,
                DEFAULT_TOR_NAME_SERVERS,
                eblockerFlagFilePath.toString(),
                CONTROL_BAR_HOST_NAME,
                CONTROL_BAR_IP_ADDRESS,
                VPN_SUBNET_IP,
                VPN_SUBNET_NETMASK,
                clock,
                dataSource,
                deviceService,
                dhcpBindListener,
                clientLeaseReader,
                networkInterfaceWrapper,
                pubSubService,
                routerAdvertisementCache);
        Assertions.assertEquals(Collections.emptyList(), eblockerDnsServer.getCustomNameServers());
    }

    @Test
    public void testGetDhcpNameServers() {
        setupDnsServer();

        List<String> nameServers = Arrays.asList("192.168.3.3", "192.168.3.4");
        DnsServerConfig config = createDnsServerConfig("dhcp", nameServers);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        Assertions.assertEquals(nameServers, eblockerDnsServer.getDhcpNameServers());
    }

    @Test
    public void testGetDhcpNameServersWithoutConfiguration() {
        eblockerDnsServer = new EblockerDnsServer(
                FLUSH_COMMAND,
                UPDATE_COMMAND,
                DEFAULT_CUSTOM_NAME_SERVERS,
                DEFAULT_LOCAL_NAMES,
                DEFAULT_TOR_NAME_SERVERS,
                eblockerFlagFilePath.toString(),
                CONTROL_BAR_HOST_NAME,
                CONTROL_BAR_IP_ADDRESS,
                VPN_SUBNET_IP,
                VPN_SUBNET_NETMASK,
                clock,
                dataSource,
                deviceService,
                dhcpBindListener,
                clientLeaseReader,
                networkInterfaceWrapper,
                pubSubService,
                routerAdvertisementCache);
        Assertions.assertEquals(Collections.emptyList(), eblockerDnsServer.getDhcpNameServers());
    }

    @Test
    public void testDisableOnMissingConfiguration() throws IOException {
        // mock enabled dns but missing config
        Files.createFile(eblockerFlagFilePath);
        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setEnabled(true);
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);

        eblockerDnsServer = new EblockerDnsServer(
                FLUSH_COMMAND,
                UPDATE_COMMAND,
                DEFAULT_CUSTOM_NAME_SERVERS,
                DEFAULT_LOCAL_NAMES,
                DEFAULT_TOR_NAME_SERVERS,
                eblockerFlagFilePath.toString(),
                CONTROL_BAR_HOST_NAME,
                CONTROL_BAR_IP_ADDRESS,
                VPN_SUBNET_IP,
                VPN_SUBNET_NETMASK,
                clock,
                dataSource,
                deviceService,
                dhcpBindListener,
                clientLeaseReader,
                networkInterfaceWrapper,
                pubSubService,
                routerAdvertisementCache);
        eblockerDnsServer.init();

        Assertions.assertFalse(Files.exists(eblockerFlagFilePath));
        Assertions.assertFalse(eblockerDnsServer.isEnabled());
        ArgumentCaptor<EblockerDnsServerState> captor = ArgumentCaptor.forClass(EblockerDnsServerState.class);
        Mockito.verify(dataSource).save(captor.capture());
        Assertions.assertFalse(captor.getValue().isEnabled());
    }

    @Test
    public void testIpChanges() {
        // setup mock device
        Device[] devices = {
                createDevice("0", "192.168.5.5"),
                createDevice("1", "192.168.5.6")
        };

        Mockito.when(deviceService.getDeviceById("0")).thenReturn(devices[0]);
        Mockito.when(deviceService.getDeviceById("1")).thenReturn(devices[1]);

        // setup mock state
        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setEnabled(true);
        state.setResolverByDeviceId(new HashMap<>());
        state.getResolverByDeviceId().put("0", "unit-test-resolver-name");
        state.getResolverByDeviceId().put("1", "unit-test-resolver-name");
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);

        // setup mock config
        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigNameByIp(new HashMap<>());
        config.getResolverConfigNameByIp().put("192.168.5.5", "unit-test-resolver-name");
        config.getResolverConfigNameByIp().put("192.168.5.6", "unit-test-resolver-name");
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        setupDnsServer();
        Mockito.reset(dataSource);

        // check device-change callback has been registered
        ArgumentCaptor<DeviceService.DeviceChangeListener> listenerCaptor = ArgumentCaptor
                .forClass(DeviceService.DeviceChangeListener.class);
        Mockito.verify(deviceService).addListener(listenerCaptor.capture());

        // trigger device change event and check ip is updated
        devices[0].setIpAddresses(Collections.singletonList(IpAddress.parse("192.168.5.10")));
        devices[1].setIpAddresses(Collections.emptyList());
        listenerCaptor.getValue().onChange(device);

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(captor.capture());
        DnsServerConfig updatedConfig = filterLast(captor, DnsServerConfig.class);
        Assertions.assertNotNull(updatedConfig);
        Assertions.assertEquals(Collections.singletonMap("192.168.5.10", "unit-test-resolver-name"),
                updatedConfig.getResolverConfigNameByIp());
    }

    @Test
    public void testIpChangesOnInit() {
        // setup mock device
        Device[] devices = {
                createDevice("0", "192.168.5.10"),
                createDevice("1", null)
        };

        Mockito.when(deviceService.getDeviceById("0")).thenReturn(devices[0]);
        Mockito.when(deviceService.getDeviceById("1")).thenReturn(devices[1]);

        // setup mock state
        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setEnabled(true);
        state.setResolverByDeviceId(new HashMap<>());
        state.getResolverByDeviceId().put("0", "unit-test-resolver-name");
        state.getResolverByDeviceId().put("1", "unit-test-resolver-name");
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);

        // setup mock config
        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigNameByIp(new HashMap<>());
        config.getResolverConfigNameByIp().put("192.168.5.5", "unit-test-resolver-name");
        config.getResolverConfigNameByIp().put("192.168.5.6", "unit-test-resolver-name");
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);

        setupDnsServer();

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(captor.capture());
        DnsServerConfig updatedConfig = filterLast(captor, DnsServerConfig.class);
        Assertions.assertNotNull(updatedConfig);
        Assertions.assertEquals(Collections.singletonMap("192.168.5.10", "unit-test-resolver-name"),
                updatedConfig.getResolverConfigNameByIp());
    }

    @Test
    public void testSetCustomResolver() {
        for (String mode : new String[]{ "dhcp", "custom", "tor" }) {
            DnsServerConfig config = new DnsServerConfig();
            config.setDefaultResolver(mode);
            Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);
            setupDnsServer();

            eblockerDnsServer.setDnsCustomResolver();

            Assertions.assertEquals("custom", eblockerDnsServer.getConfig().getDefaultResolver());
        }
    }

    @Test
    public void testAddWireGuardProviderResolverSplitsFamilyResolvers() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setResolverConfigs(new HashMap<>());
        storedConfig.setResolverConfigNameByIp(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        boolean registered = eblockerDnsServer.addWireGuardProviderResolver(5,
                List.of("10.0.0.53", "2001:db8::53"), "10.99.0.2", "fd00::2");
        Assertions.assertTrue(registered);
        DnsServerConfig mixed = eblockerDnsServer.getConfig();
        Assertions.assertTrue(mixed.getResolverConfigs().containsKey("wgprovider-5"));
        Assertions.assertEquals(List.of("10.0.0.53"),
                mixed.getResolverConfigs().get("wgprovider-5").getNameServers().stream()
                        .map(n -> n.getAddress().toString()).collect(Collectors.toList()));
        Assertions.assertFalse(mixed.getResolverConfigs().get("wgprovider-5")
                .getOptions().containsKey(ResolverConfig.OPTION_KEY_BIND_HOST),
                "provider resolvers must not rely on CoreDNS-ignored bind_host options");
        Assertions.assertTrue(mixed.getResolverConfigs().containsKey("wgprovider-5-v6"));
        Assertions.assertEquals(List.of("2001:db8::53"),
                mixed.getResolverConfigs().get("wgprovider-5-v6").getNameServers().stream()
                        .map(n -> n.getAddress().toString()).collect(Collectors.toList()));

        // IPv6-only DNS list uses the IPv6 tunnel address as primary bind host.
        Assertions.assertTrue(eblockerDnsServer.addWireGuardProviderResolver(6,
                List.of("2001:db8::53"), null, "fd00::6"));
        DnsServerConfig v6Only = eblockerDnsServer.getConfig();
        Assertions.assertTrue(v6Only.getResolverConfigs().containsKey("wgprovider-6"));
        Assertions.assertFalse(v6Only.getResolverConfigs().containsKey("wgprovider-6-v6"));
        Assertions.assertEquals(List.of("2001:db8::53"),
                v6Only.getResolverConfigs().get("wgprovider-6").getNameServers().stream()
                        .map(n -> n.getAddress().toString()).collect(Collectors.toList()));

        // Mixed servers without an IPv6 tunnel bind host only register IPv4 safely.
        Assertions.assertTrue(eblockerDnsServer.addWireGuardProviderResolver(7,
                List.of("10.0.0.53", "2001:db8::53"), "10.99.0.7", null));
        DnsServerConfig v4OnlyBind = eblockerDnsServer.getConfig();
        Assertions.assertTrue(v4OnlyBind.getResolverConfigs().containsKey("wgprovider-7"));
        Assertions.assertFalse(v4OnlyBind.getResolverConfigs().containsKey("wgprovider-7-v6"));
        Assertions.assertEquals(1, v4OnlyBind.getResolverConfigs().get("wgprovider-7")
                .getNameServers().size());
        Mockito.verify(pubSubService, Mockito.atLeastOnce()).publish(Channels.DNS_CONFIG, UPDATE_COMMAND);
    }

    @Test
    public void testUseWireGuardProviderResolverAndRemoveRestoresMapping() {
        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setResolverByDeviceId(new HashMap<>());
        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigs(new HashMap<>());
        config.setResolverConfigNameByIp(new HashMap<>());
        config.getResolverConfigs().put("wgprovider-7", new ResolverConfig());
        config.getResolverConfigs().put("wgprovider-7-v6", new ResolverConfig());
        config.getResolverConfigs().put("tor", new ResolverConfig());
        config.getResolverConfigNameByIp().put("192.168.3.3", "wgprovider-7");
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);
        Mockito.when(dataSource.getCurrentNetworkState()).thenReturn(NetworkStateId.PLUG_AND_PLAY);
        setupDnsServer();

        eblockerDnsServer.useWireGuardProviderResolver(device, 7);
        Assertions.assertEquals("wgprovider-7", config.getResolverConfigNameByIp().get("192.168.3.3"));
        Assertions.assertEquals("wgprovider-7", state.getResolverByDeviceId().get("id"));

        eblockerDnsServer.removeWireGuardProviderResolver(7);
        Assertions.assertFalse(config.getResolverConfigs().containsKey("wgprovider-7"));
        Assertions.assertFalse(config.getResolverConfigs().containsKey("wgprovider-7-v6"));
        Assertions.assertTrue(config.getResolverConfigs().containsKey("tor"));
        Assertions.assertFalse(config.getResolverConfigNameByIp().containsValue("wgprovider-7"));
        Assertions.assertFalse(state.getResolverByDeviceId().containsKey("id"));
    }

    @Test
    public void testWireGuardProviderResolverMapsDeviceIpv6ToV6CompanionResolver() {
        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setResolverByDeviceId(new HashMap<>());
        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigs(new HashMap<>());
        config.setResolverConfigNameByIp(new HashMap<>());
        config.getResolverConfigs().put("wgprovider-5", new ResolverConfig());
        config.getResolverConfigs().put("wgprovider-5-v6", new ResolverConfig());
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);
        Mockito.when(dataSource.getCurrentNetworkState()).thenReturn(NetworkStateId.PLUG_AND_PLAY);
        Device dualStack = createDevice("dual", null);
        dualStack.setIpAddresses(List.of(IpAddress.parse("192.168.3.50"), IpAddress.parse("2001:db8:1::50")));
        Mockito.when(deviceService.getDeviceById("dual")).thenReturn(dualStack);
        setupDnsServer();

        eblockerDnsServer.useWireGuardProviderResolver(dualStack, 5);
        Assertions.assertEquals("wgprovider-5", config.getResolverConfigNameByIp().get("192.168.3.50"));
        Assertions.assertEquals("wgprovider-5-v6", config.getResolverConfigNameByIp().get("2001:db8:1::50"));
        // Without a v6 companion resolver IPv6 clients stay on the primary resolver.
        config.getResolverConfigs().remove("wgprovider-5-v6");
        eblockerDnsServer.refreshWireGuardDnsState();
        Assertions.assertEquals("wgprovider-5", config.getResolverConfigNameByIp().get("2001:db8:1::50"));
    }

    @Test
    public void testRemoveOrphanWireGuardProviderResolversKeepsValidProfiles() {
        EblockerDnsServerState state = new EblockerDnsServerState();
        state.setResolverByDeviceId(new HashMap<>());
        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigs(new HashMap<>());
        config.setResolverConfigNameByIp(new HashMap<>());
        config.getResolverConfigs().put("wgprovider-8", new ResolverConfig());
        config.getResolverConfigs().put("wgprovider-8-v6", new ResolverConfig());
        config.getResolverConfigs().put("wgprovider-9", new ResolverConfig());
        config.getResolverConfigs().put("tor", new ResolverConfig());
        config.getResolverConfigNameByIp().put("192.168.3.3", "wgprovider-9");
        Mockito.when(dataSource.get(EblockerDnsServerState.class)).thenReturn(state);
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(config);
        Mockito.when(dataSource.getCurrentNetworkState()).thenReturn(NetworkStateId.PLUG_AND_PLAY);
        setupDnsServer();

        Assertions.assertTrue(eblockerDnsServer.removeOrphanWireGuardProviderResolvers(Set.of(8)));
        Assertions.assertTrue(config.getResolverConfigs().containsKey("wgprovider-8"));
        Assertions.assertTrue(config.getResolverConfigs().containsKey("wgprovider-8-v6"));
        Assertions.assertFalse(config.getResolverConfigs().containsKey("wgprovider-9"));
        Assertions.assertTrue(config.getResolverConfigs().containsKey("tor"));
        Assertions.assertNull(config.getResolverConfigNameByIp().get("192.168.3.3"));
        Assertions.assertFalse(eblockerDnsServer.removeOrphanWireGuardProviderResolvers(Set.of(8)));
    }

    private DnsServerConfig createDnsServerConfig(String resolverName, List<String> nameServers) {
        ResolverConfig resolverConfig = new ResolverConfig();
        resolverConfig.setNameServers(nameServers.stream()
                .map(IpAddress::parse)
                .map(n -> new NameServer(NameServer.Protocol.UDP, n, 53)).collect(Collectors.toList()));
        DnsServerConfig dnsServerConfig = new DnsServerConfig();
        dnsServerConfig.setResolverConfigs(Collections.singletonMap(resolverName, resolverConfig));
        return dnsServerConfig;
    }

    @Test
    public void testWireGuardDnsMappingFiltersByAuthorizationServerUlaAndMixedFamily() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        String ula = "fd12:3456:789a:1::/64";
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6State()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(ula);

        Device allowedDevice = createDevice("allowed", "192.168.3.20");
        allowedDevice.setDefaultSystemUser(10);
        allowedDevice.setAssignedUser(10);
        allowedDevice.setWireGuardEnabled(true);
        Device deniedDevice = createDevice("denied", "192.168.3.21");
        deniedDevice.setDefaultSystemUser(20);
        deniedDevice.setAssignedUser(20);
        deniedDevice.setWireGuardEnabled(false);
        Mockito.when(deviceService.getDeviceById("allowed")).thenReturn(allowedDevice);
        Mockito.when(deviceService.getDeviceById("denied")).thenReturn(deniedDevice);

        UserService userService = Mockito.mock(UserService.class);
        Mockito.when(userService.getUserById(10)).thenReturn(systemUser(10));
        Mockito.when(userService.getUserById(20)).thenReturn(systemUser(20));
        WireGuardAuthorizedRuntimePeerSelector selector =
                new WireGuardAuthorizedRuntimePeerSelector(deviceService,
                        new org.eblocker.server.http.service.WireGuardAuthorizationService(dataSource, userService));
        eblockerDnsServer.setWireGuardPeerSelector(selector);

        WireGuardPeer allowed = peer(1, "10.13.13.2/32", ula, "allowed");
        WireGuardPeer denied = peer(2, "10.13.13.3/32", ula, "denied");
        WireGuardPeer missing = peer(3, "10.13.13.4/32", ula, "missing");
        WireGuardPeer unbound = peer(4, "10.13.13.5/32", ula, null);
        WireGuardPeer mismatched = peer(5, "10.13.13.6/32", "fd99:1234:5678:1::/64", null);
        Mockito.when(dataSource.getAll(WireGuardPeer.class))
                .thenReturn(List.of(allowed, denied, missing, unbound, mismatched));

        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setFilteredPeers(Collections.emptySet());
        storedConfig.setFilteredPeerDefaultAllow(Collections.emptySet());
        storedConfig.setResolverConfigs(new HashMap<>());
        storedConfig.setResolverConfigNameByIp(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);

        eblockerDnsServer.addVpnResolver(9, List.of("10.0.0.53"), "10.13.13.1");
        eblockerDnsServer.useVpnResolver(allowedDevice, 9);
        eblockerDnsServer.setFilteredPeers(Set.of(IpAddress.parse("192.168.3.20")),
                Set.of(IpAddress.parse("192.168.3.21")));

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(captor.capture());
        DnsServerConfig config = filterLast(captor, DnsServerConfig.class);
        Assertions.assertEquals("vpn-9", config.getResolverConfigNameByIp().get("10.13.13.2"));
        Assertions.assertEquals("vpn-9", config.getResolverConfigNameByIp().get("fd12:3456:789a:1::2"));
        Assertions.assertNull(config.getResolverConfigNameByIp().get("10.13.13.3"));
        Assertions.assertNull(config.getResolverConfigNameByIp().get("fd12:3456:789a:1::3"));
        Assertions.assertNull(config.getResolverConfigNameByIp().get("10.13.13.4"));
        Assertions.assertNull(config.getResolverConfigNameByIp().get("fd12:3456:789a:1::4"));
        Assertions.assertTrue(config.getFilteredPeers().contains("10.13.13.2"));
        Assertions.assertTrue(config.getFilteredPeers().contains("fd12:3456:789a:1::2"));
        Assertions.assertFalse(config.getFilteredPeers().contains("10.13.13.3"));
        Assertions.assertFalse(config.getFilteredPeers().contains("fd12:3456:789a:1::3"));
        Assertions.assertFalse(config.getFilteredPeers().contains("10.13.13.4"));
        Assertions.assertTrue(config.getFilteredPeersDefaultAllow().contains("10.13.13.5"));
        Assertions.assertTrue(config.getFilteredPeersDefaultAllow().contains("fd12:3456:789a:1::5"));
        Assertions.assertTrue(config.getFilteredPeersDefaultAllow().contains("10.13.13.6"));
        Assertions.assertFalse(config.getFilteredPeersDefaultAllow().contains("fd99:1234:5678:1::6"));
        Assertions.assertFalse(config.getFilteredPeersDefaultAllow().contains("10.13.13.3"));
        Assertions.assertFalse(config.getFilteredPeersDefaultAllow().contains("10.13.13.4"));
    }

    @Test
    public void testWireGuardIpv6MappingDropsOnLiteDisableTeardownAndAuthorizationRevoke() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        String ula = "fd12:3456:789a:1::/64";
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6State()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(ula);
        WireGuardPeer peer = peer(1, "10.13.13.2/32", ula, null);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(peer));
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setFilteredPeers(Collections.emptySet());
        storedConfig.setFilteredPeerDefaultAllow(Collections.emptySet());
        storedConfig.setResolverConfigs(new HashMap<>());
        storedConfig.setResolverConfigNameByIp(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);
        eblockerDnsServer.setFilteredPeers(Collections.emptySet(), Collections.emptySet());

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(captor.capture());
        DnsServerConfig dual = filterLast(captor, DnsServerConfig.class);
        Assertions.assertTrue(dual.getFilteredPeersDefaultAllow().contains("10.13.13.2"));
        Assertions.assertTrue(dual.getFilteredPeersDefaultAllow().contains("fd12:3456:789a:1::2"));

        // FULL -> LITE: IPv6 peer address mapping must disappear, IPv4 stays.
        Mockito.when(dataSource.getWireGuardIpv6State()).thenReturn(false);
        eblockerDnsServer.refreshWireGuardDnsState();
        DnsServerConfig lite = filterLast(captor, DnsServerConfig.class);
        Assertions.assertTrue(lite.getFilteredPeersDefaultAllow().contains("10.13.13.2"));
        Assertions.assertFalse(lite.getFilteredPeersDefaultAllow().contains("fd12:3456:789a:1::2"));

        // Server AUS/disabled: no peer tunnel addresses remain mapped.
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(false);
        eblockerDnsServer.refreshWireGuardDnsState();
        DnsServerConfig aus = filterLast(captor, DnsServerConfig.class);
        Assertions.assertFalse(aus.getFilteredPeersDefaultAllow().contains("10.13.13.2"));
        Assertions.assertFalse(aus.getFilteredPeersDefaultAllow().contains("fd12:3456:789a:1::2"));
        Assertions.assertTrue(aus.getFilteredPeers().isEmpty());
    }

    @Test
    public void testWireGuardAuthorizationRevokeRemovesResolverAndFilterMapping() {
        setupDnsServer();
        Mockito.reset(dataSource, pubSubService);
        String ula = "fd12:3456:789a:1::/64";
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6State()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(ula);
        Device allowedDevice = createDevice("allowed", "192.168.3.20");
        allowedDevice.setDefaultSystemUser(10);
        allowedDevice.setAssignedUser(10);
        allowedDevice.setWireGuardEnabled(true);
        Mockito.when(deviceService.getDeviceById("allowed")).thenReturn(allowedDevice);
        UserService userService = Mockito.mock(UserService.class);
        Mockito.when(userService.getUserById(10)).thenReturn(systemUser(10));
        eblockerDnsServer.setWireGuardPeerSelector(
                new WireGuardAuthorizedRuntimePeerSelector(deviceService,
                        new org.eblocker.server.http.service.WireGuardAuthorizationService(dataSource, userService)));
        WireGuardPeer peer = peer(1, "10.13.13.2/32", ula, "allowed");
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(peer));
        DnsServerConfig storedConfig = new DnsServerConfig();
        storedConfig.setFilteredPeers(Collections.emptySet());
        storedConfig.setFilteredPeerDefaultAllow(Collections.emptySet());
        storedConfig.setResolverConfigs(new HashMap<>());
        storedConfig.setResolverConfigNameByIp(new HashMap<>());
        Mockito.when(dataSource.get(DnsServerConfig.class)).thenReturn(storedConfig);
        eblockerDnsServer.addVpnResolver(9, List.of("10.0.0.53"), "10.13.13.1");
        eblockerDnsServer.useVpnResolver(allowedDevice, 9);
        eblockerDnsServer.setFilteredPeers(Set.of(IpAddress.parse("192.168.3.20")), Collections.emptySet());
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).save(captor.capture());
        DnsServerConfig before = filterLast(captor, DnsServerConfig.class);
        Assertions.assertEquals("vpn-9", before.getResolverConfigNameByIp().get("10.13.13.2"));
        Assertions.assertTrue(before.getFilteredPeers().contains("10.13.13.2"));

        allowedDevice.setWireGuardEnabled(false);
        eblockerDnsServer.refreshWireGuardDnsState();
        DnsServerConfig after = filterLast(captor, DnsServerConfig.class);
        Assertions.assertNull(after.getResolverConfigNameByIp().get("10.13.13.2"));
        Assertions.assertNull(after.getResolverConfigNameByIp().get("fd12:3456:789a:1::2"));
        Assertions.assertFalse(after.getFilteredPeers().contains("10.13.13.2"));
        Assertions.assertFalse(after.getFilteredPeers().contains("fd12:3456:789a:1::2"));
        Assertions.assertEquals("vpn-9", after.getResolverConfigNameByIp().get("192.168.3.20"));
    }

    private UserModule systemUser(int id) {
        return new UserModule(id, 1, "system-" + id, "SYSTEM", null, null,
                true, null, null, null, null, null);
    }

    private WireGuardPeer peer(int id, String allowedIp, String ula, String deviceId) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(id);
        peer.setDeviceId(deviceId);
        peer.setAllowedIp(allowedIp);
        int host = Integer.parseInt(allowedIp.substring("10.13.13.".length(), allowedIp.indexOf('/')));
        peer.setAllowedIp6(ula.replace("::/64", "") + "::" + Integer.toHexString(host) + "/128");
        return peer;
    }

    private void setupDnsServer() {
        eblockerDnsServer = new EblockerDnsServer(
                FLUSH_COMMAND,
                UPDATE_COMMAND,
                DEFAULT_CUSTOM_NAME_SERVERS,
                DEFAULT_LOCAL_NAMES,
                DEFAULT_TOR_NAME_SERVERS,
                eblockerFlagFilePath.toString(),
                CONTROL_BAR_HOST_NAME,
                CONTROL_BAR_IP_ADDRESS,
                VPN_SUBNET_IP,
                VPN_SUBNET_NETMASK,
                clock,
                dataSource,
                deviceService,
                dhcpBindListener,
                clientLeaseReader,
                networkInterfaceWrapper,
                pubSubService,
                routerAdvertisementCache);
        eblockerDnsServer.init();
        eblockerDnsServer.addListener(listener);
    }

    private Device createDevice(String id, String ipAddress) {
        Device device = new Device();
        device.setId(id);
        if (ipAddress != null) {
            device.setIpAddresses(Collections.singletonList(IpAddress.parse(ipAddress)));
        }
        return device;
    }

    private <T> T filterLast(ArgumentCaptor<?> captor, Class<T> clazz) {
        List<T> filteredValues = filterValues(captor, clazz);
        for (int i = filteredValues.size() - 1; i >= 0; --i) {
            if (clazz.isInstance(filteredValues.get(i))) {
                return filteredValues.get(i);
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private <T> List<T> filterValues(ArgumentCaptor<?> captor, Class<T> clazz) {
        return captor.getAllValues().stream().filter(clazz::isInstance).map(o -> (T) o).collect(Collectors.toList());
    }

    private RouterAdvertisementCache.Entry createRouterAdvertisementEntry(long lastUpdate, int lifetime, int rdnsLifetime, Ip6Address... nameServer) {
        List<Option> options = nameServer.length != 0 ? Collections.singletonList(new RecursiveDnsServerOption(rdnsLifetime, Arrays.asList(nameServer))) : Collections.emptyList();
        return new RouterAdvertisementCache.Entry(null, lastUpdate, lifetime, new RouterAdvertisement(null, null, null, null, (short) 0, false, false, false, null, lifetime, 0, 0, options));
    }
}
