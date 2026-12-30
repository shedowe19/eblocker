package org.eblocker.server.http.backup;

import org.eblocker.server.common.data.NetworkConfiguration;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.LocalDnsZone;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestService;
import org.eblocker.server.common.data.dns.LocalDnsZoneValidationException;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.http.service.DnsService;
import org.eblocker.server.http.service.DnsStatisticsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DnsBackupLocalZonesTest extends BackupProviderTestBase {
    private DnsBackupProvider provider;
    private DnsService dnsService;

    @BeforeEach
    void setUp() {
        dnsService = Mockito.mock(DnsService.class);
        provider = new DnsBackupProvider(dnsService);
        DnsResolvers resolvers = new DnsResolvers();
        resolvers.setCustomNameServers(List.of("8.8.8.8"));
        when(dnsService.getDnsResolvers()).thenReturn(resolvers);
    }

    @Test
    void roundtripIncludesLocalDnsZones() throws IOException {
        LocalDnsZone zone = new LocalDnsZone(true, "fritz.box.", "192.168.1.1", 53, "Router", null, true, false);
        when(dnsService.isEnabled()).thenReturn(true);
        when(dnsService.getLocalDnsRecords()).thenReturn(List.of());
        when(dnsService.getLocalDnsZones()).thenReturn(List.of(zone));
        when(dnsService.validateLocalDnsZones(anyList())).thenReturn(List.of(zone));

        exportVerifyImport(provider);

        ArgumentCaptor<List<LocalDnsZone>> captor = ArgumentCaptor.forClass(List.class);
        verify(dnsService).setLocalDnsZones(captor.capture());
        assertEquals(1, captor.getValue().size());
        assertEquals("fritz.box.", captor.getValue().get(0).getZone());
        assertEquals("192.168.1.1", captor.getValue().get(0).getTargetAddress());
        assertTrue(captor.getValue().get(0).isAllowTor());
        // Status in backup equals current status -> no network re-apply/setStatus.
        verify(dnsService, never()).setStatus(anyBoolean());
    }

    @Test
    void verifyAndImportRejectInvalidLocalDnsZone() throws IOException {
        byte[] backup = backupJson(
                "{\"enabled\":true,\"localDnsZones\":[{\"enabled\":true,\"zone\":\"fritz.box\",\"targetAddress\":\"8.8.8.8\",\"port\":53}]}");
        when(dnsService.validateLocalDnsZones(anyList())).thenThrow(
                new LocalDnsZoneValidationException("LOCAL_ZONE_TARGET_NOT_ALLOWED", "public target"));

        assertThrows(CorruptedBackupException.class, () -> provider.verifyConfiguration(jarStream(backup), 42));
        assertThrows(CorruptedBackupException.class, () -> provider.importConfiguration(jarStream(backup), 42));
        verify(dnsService, never()).setLocalDnsZones(anyList());
        verify(dnsService, never()).setStatus(Mockito.anyBoolean());
    }

    @Test
    void legacyBackupWithoutLocalZonesRestoresEmptyList() throws IOException {
        byte[] backup = backupJson(
                "{\"enabled\":true,\"dnsResolvers\":{\"customNameServers\":[\"8.8.8.8\"],\"dhcpNameServers\":[],\"customResolverMode\":\"default\"},\"localDnsRecords\":[]}");
        when(dnsService.isEnabled()).thenReturn(false);
        when(dnsService.validateLocalDnsZones(anyList())).thenReturn(List.of());

        provider.importConfiguration(jarStream(backup), 42);

        verify(dnsService).setLocalDnsZones(List.of());
        verify(dnsService).setStatus(true);
    }

    @Test
    void importWithUnchangedStatusDoesNotCallSetStatusButRestoresAllDnsConfig() throws IOException {
        LocalDnsZone zone = new LocalDnsZone(true, "fritz.box.", "192.168.1.1", 53, "Router", null, false, false);
        byte[] backup = backupJson(
                "{\"enabled\":true,\"dnsResolvers\":{\"customNameServers\":[\"8.8.8.8\"],\"dhcpNameServers\":[],\"customResolverMode\":\"default\"},"
                        + "\"localDnsRecords\":[{\"name\":\"host.fritz.box\",\"builtin\":false,\"hidden\":false,\"ipAddress\":\"192.168.1.9\"}],"
                        + "\"localDnsZones\":[{\"enabled\":true,\"zone\":\"fritz.box.\",\"targetAddress\":\"192.168.1.1\",\"port\":53}]}");
        when(dnsService.isEnabled()).thenReturn(true);
        when(dnsService.validateLocalDnsZones(anyList())).thenReturn(List.of(zone));

        provider.importConfiguration(jarStream(backup), 42);

        verify(dnsService, never()).setStatus(anyBoolean());
        verify(dnsService).setDnsResolvers(any());
        verify(dnsService).setLocalDnsRecords(anyList());
        ArgumentCaptor<List<LocalDnsZone>> captor = ArgumentCaptor.forClass(List.class);
        verify(dnsService).setLocalDnsZones(captor.capture());
        assertEquals("fritz.box.", captor.getValue().get(0).getZone());
    }

    @Test
    void verifyWithChangedStatusDoesNotMutateOrCallSetStatus() throws IOException {
        byte[] backup = backupJson(
                "{\"enabled\":true,\"dnsResolvers\":{\"customNameServers\":[\"8.8.8.8\"],\"dhcpNameServers\":[],\"customResolverMode\":\"default\"},\"localDnsRecords\":[]}");
        when(dnsService.isEnabled()).thenReturn(false);
        when(dnsService.validateLocalDnsZones(anyList())).thenReturn(List.of());

        provider.verifyConfiguration(jarStream(backup), 42);

        verify(dnsService, never()).setStatus(anyBoolean());
        verify(dnsService, never()).setDnsResolvers(any());
        verify(dnsService, never()).setLocalDnsRecords(anyList());
        verify(dnsService, never()).setLocalDnsZones(anyList());
    }

    @Test
    void realDnsServiceImportWithUnchangedStatusSkipsNetworkReapplyButRestoresRule() throws IOException {
        NetworkServices networkServices = Mockito.mock(NetworkServices.class);
        NetworkStateMachine networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        EblockerDnsServer dnsServer = Mockito.mock(EblockerDnsServer.class);
        DnsStatisticsService statisticsService = Mockito.mock(DnsStatisticsService.class);
        DnsService realDnsService = new DnsService(networkServices, networkStateMachine, dnsServer,
                statisticsService, Mockito.mock(LocalDnsZoneTestService.class));
        DnsBackupProvider realProvider = new DnsBackupProvider(realDnsService);

        when(dnsServer.isEnabled()).thenReturn(true);
        when(dnsServer.getOwnIpAddresses()).thenReturn(Set.of());
        when(dnsServer.getLocalDnsZones()).thenReturn(List.of());
        when(dnsServer.setLocalDnsZones(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(dnsServer.setLocalDnsRecords(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        DnsResolvers currentResolvers = new DnsResolvers();
        currentResolvers.setCustomNameServers(List.of("8.8.8.8"));
        when(dnsServer.getDnsResolvers()).thenReturn(currentResolvers);
        when(dnsServer.getLocalDnsRecords()).thenReturn(List.of());
        byte[] backup = backupJson(
                "{\"enabled\":true,\"dnsResolvers\":{\"customNameServers\":[\"8.8.8.8\"],\"dhcpNameServers\":[],\"customResolverMode\":\"default\"},"
                        + "\"localDnsRecords\":[],"
                        + "\"localDnsZones\":[{\"enabled\":true,\"zone\":\"fritz.box\",\"targetAddress\":\"192.168.1.1\",\"port\":53}]}");

        realProvider.importConfiguration(jarStream(backup), 42);

        verify(networkStateMachine, never()).updateConfiguration(any());
        ArgumentCaptor<List<LocalDnsZone>> zoneCaptor = ArgumentCaptor.forClass(List.class);
        verify(dnsServer).setLocalDnsZones(zoneCaptor.capture());
        assertEquals("fritz.box.", zoneCaptor.getValue().get(0).getZone());
        assertEquals("192.168.1.1", zoneCaptor.getValue().get(0).getTargetAddress());
        verify(dnsServer).setDnsResolvers(any());
        verify(dnsServer).setLocalDnsRecords(anyList());
    }

    @Test
    void realDnsServiceImportWithChangedStatusKeepsNetworkReapplyBehaviorAndRestoresRule() throws IOException {
        NetworkServices networkServices = Mockito.mock(NetworkServices.class);
        NetworkStateMachine networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        EblockerDnsServer dnsServer = Mockito.mock(EblockerDnsServer.class);
        DnsStatisticsService statisticsService = Mockito.mock(DnsStatisticsService.class);
        NetworkConfiguration networkConfiguration = new NetworkConfiguration();
        when(networkServices.getCurrentNetworkConfiguration()).thenReturn(networkConfiguration);
        DnsService realDnsService = new DnsService(networkServices, networkStateMachine, dnsServer,
                statisticsService, Mockito.mock(LocalDnsZoneTestService.class));
        DnsBackupProvider realProvider = new DnsBackupProvider(realDnsService);

        when(dnsServer.isEnabled()).thenReturn(false);
        when(dnsServer.getOwnIpAddresses()).thenReturn(Set.of());
        when(dnsServer.getLocalDnsZones()).thenReturn(List.of());
        when(dnsServer.setLocalDnsZones(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(dnsServer.setLocalDnsRecords(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(dnsServer.getDnsResolvers()).thenReturn(new DnsResolvers());
        when(dnsServer.getLocalDnsRecords()).thenReturn(List.of());
        byte[] backup = backupJson(
                "{\"enabled\":true,\"dnsResolvers\":{\"customNameServers\":[\"8.8.8.8\"],\"dhcpNameServers\":[],\"customResolverMode\":\"default\"},"
                        + "\"localDnsRecords\":[],"
                        + "\"localDnsZones\":[{\"enabled\":true,\"zone\":\"fritz.box\",\"targetAddress\":\"192.168.1.1\",\"port\":53}]}");

        realProvider.importConfiguration(jarStream(backup), 42);

        verify(networkStateMachine).updateConfiguration(networkConfiguration);
        assertTrue(networkConfiguration.isDnsServer());
        verify(dnsServer).setLocalDnsZones(anyList());
    }

    private byte[] backupJson(String json) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            jar.putNextEntry(new java.util.jar.JarEntry(DnsBackupProvider.DNS_ENTRY));
            jar.write(json.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        return out.toByteArray();
    }

    private JarInputStream jarStream(byte[] backup) throws IOException {
        return new JarInputStream(new ByteArrayInputStream(backup));
    }
}
