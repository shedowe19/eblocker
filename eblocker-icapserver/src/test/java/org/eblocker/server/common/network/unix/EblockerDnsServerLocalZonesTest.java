package org.eblocker.server.common.network.unix;

import org.eblocker.server.common.TestClock;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.dns.DnsServerConfig;
import org.eblocker.server.common.data.dns.LocalDnsZone;
import org.eblocker.server.common.data.dns.LocalDnsZoneValidationException;
import org.eblocker.server.common.data.dns.LocalDnsZoneValidator;
import org.eblocker.server.common.network.DhcpBindListener;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.RouterAdvertisementCache;
import org.eblocker.server.common.pubsub.Channels;
import org.eblocker.server.common.pubsub.PubSubService;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EblockerDnsServerLocalZonesTest {
    private DataSource dataSource;
    private NetworkInterfaceWrapper networkInterface;
    private PubSubService pubSubService;
    private EblockerDnsServer dnsServer;

    @BeforeEach
    void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        networkInterface = Mockito.mock(NetworkInterfaceWrapper.class);
        pubSubService = Mockito.mock(PubSubService.class);
        when(networkInterface.getFirstIPv4Address()).thenReturn(Ip4Address.parse("10.10.10.100"));
        when(networkInterface.getAddresses()).thenReturn(Collections.emptyList());

        dnsServer = new EblockerDnsServer(
                "flush",
                "update",
                "1.1.1.1",
                "eblocker.box",
                "udp:127.0.0.1:9053",
                "/tmp/enabled",
                "controlbar.example",
                Ip4Address.parse("139.59.206.208"),
                "10.8.0.0",
                "255.255.255.0",
                new TestClock(LocalDateTime.of(2026, 12, 30, 6, 0)),
                dataSource,
                Mockito.mock(DeviceService.class),
                Mockito.mock(DhcpBindListener.class),
                Mockito.mock(DhcpClientLeaseReader.class),
                networkInterface,
                pubSubService,
                Mockito.mock(RouterAdvertisementCache.class));
    }

    @Test
    void getLocalDnsZonesReturnsEmptyListWhenConfigHasNone() {
        DnsServerConfig config = new DnsServerConfig();
        config.setLocalDnsZones(null);
        when(dataSource.get(DnsServerConfig.class)).thenReturn(config);
        assertTrue(dnsServer.getLocalDnsZones().isEmpty());
    }

    @Test
    void setLocalDnsZonesValidatesNormalizesPersistsAndPublishesUpdate() {
        DnsServerConfig config = new DnsServerConfig();
        when(dataSource.get(DnsServerConfig.class)).thenReturn(config);
        LocalDnsZone input = new LocalDnsZone();
        input.setEnabled(true);
        input.setZone("FRITZ.BOX");
        input.setTargetAddress("192.168.1.1");
        input.setAllowTor(true);

        List<LocalDnsZone> result = dnsServer.setLocalDnsZones(List.of(input));

        assertEquals(1, result.size());
        assertEquals("fritz.box.", result.get(0).getZone());
        assertEquals(53, result.get(0).getPort());
        assertEquals("192.168.1.1", result.get(0).getTargetAddress());

        ArgumentCaptor<DnsServerConfig> captor = ArgumentCaptor.forClass(DnsServerConfig.class);
        verify(dataSource).save(captor.capture());
        assertEquals("fritz.box.", captor.getValue().getLocalDnsZones().get(0).getZone());
        verify(pubSubService).publish(Channels.DNS_CONFIG, "update");
    }

    @Test
    void setLocalDnsZonesRejectsInvalidRuleWithoutSaving() {
        DnsServerConfig config = new DnsServerConfig();
        when(dataSource.get(DnsServerConfig.class)).thenReturn(config);
        LocalDnsZone publicTarget = new LocalDnsZone();
        publicTarget.setEnabled(true);
        publicTarget.setZone("fritz.box");
        publicTarget.setTargetAddress("8.8.8.8");
        LocalDnsZoneValidationException e = assertThrows(LocalDnsZoneValidationException.class,
                () -> dnsServer.setLocalDnsZones(List.of(publicTarget)));
        assertEquals(LocalDnsZoneValidator.ERROR_TARGET_NOT_ALLOWED, e.getCode());

        LocalDnsZone ownTarget = new LocalDnsZone();
        ownTarget.setEnabled(true);
        ownTarget.setZone("fritz.box");
        ownTarget.setTargetAddress("10.10.10.100");
        LocalDnsZoneValidationException own = assertThrows(LocalDnsZoneValidationException.class,
                () -> dnsServer.setLocalDnsZones(List.of(ownTarget)));
        assertEquals(LocalDnsZoneValidator.ERROR_TARGET_OWN_ADDRESS, own.getCode());

        verify(dataSource, never()).save(any(DnsServerConfig.class));
        verify(pubSubService, never()).publish(Mockito.anyString(), Mockito.anyString());
        assertTrue(config.getLocalDnsZones().isEmpty());
    }

    @Test
    void ownIpAddressesIncludeVpnAndInterfaceAddresses() {
        when(networkInterface.getVpnIpv4Address()).thenReturn(Ip4Address.parse("10.8.0.1"));
        assertTrue(dnsServer.getOwnIpAddresses().contains("10.10.10.100"));
        assertTrue(dnsServer.getOwnIpAddresses().contains("10.8.0.1"));
    }
}
