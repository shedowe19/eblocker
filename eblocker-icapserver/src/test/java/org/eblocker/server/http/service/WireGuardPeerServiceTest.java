package org.eblocker.server.http.service;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardPeerServiceTest {

    private static final String PRIVATE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PUBLIC_KEY = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String PRESHARED_KEY = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";

    private static final String ULA = "fd12:3456:789a:1::/64";

    private DataSource dataSource;
    private WireGuardPeerSyncService peerSyncService;
    private NetworkStateMachine networkStateMachine;
    private WireGuardServerControlService controlService;
    private EblockerDnsServer dnsServer;
    private Path fakeWg;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = Mockito.mock(DataSource.class);
        peerSyncService = Mockito.mock(WireGuardPeerSyncService.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        controlService = Mockito.mock(WireGuardServerControlService.class);
        dnsServer = Mockito.mock(EblockerDnsServer.class);
        fakeWg = createFakeWg(false);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(Collections.emptyList());
        Mockito.when(controlService.ensureUla()).thenReturn(ULA);
    }

    @AfterEach
    void tearDown() throws Exception {
        Files.deleteIfExists(fakeWg);
    }

    @Test
    void createPeerAllocatesAddressGeneratesKeysPersistsAndSyncs() throws Exception {
        Mockito.when(dataSource.nextId(WireGuardPeer.class)).thenReturn(7);
        Mockito.when(dataSource.save(Mockito.any(WireGuardPeer.class), Mockito.eq(7)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        WireGuardPeer peer = service(fakeWg).createPeer(" Phone ");

        assertEquals(7, peer.getId());
        assertEquals("Phone", peer.getName());
        assertEquals("10.13.13.2/32", peer.getAllowedIp());
        assertEquals(PRIVATE_KEY, peer.getPrivateKey());
        assertEquals(PUBLIC_KEY, peer.getPublicKey());
        assertEquals(PRESHARED_KEY, peer.getPresharedKey());
        assertFalse(peer.isAllowLanAccess());
        assertEquals(null, peer.getAllowedIp6());

        Mockito.verify(dataSource).save(peer, 7);
        ArgumentCaptor<List<WireGuardPeer>> captor = ArgumentCaptor.forClass(List.class);
        Mockito.verify(peerSyncService).synchronize(captor.capture(), Mockito.eq(false), Mockito.isNull());
        assertEquals(List.of(peer), captor.getValue());
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
    }

    @Test
    void createPeerInFullAssignsDeterministicIpv6UlaAddress() throws Exception {
        WireGuardPeer first = peer(1, "10.13.13.2/32");
        WireGuardPeer tenth = peer(2, "10.13.13.10/32");
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(first, tenth));
        Mockito.when(dataSource.nextId(WireGuardPeer.class)).thenReturn(3);
        Mockito.when(dataSource.save(Mockito.any(WireGuardPeer.class), Mockito.eq(3)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        WireGuardPeer created = service(fakeWg).createPeer("Laptop", WireGuardExperimentMode.FULL);

        assertEquals("10.13.13.3/32", created.getAllowedIp());
        assertEquals("fd12:3456:789a:1::3/128", created.getAllowedIp6());
        Mockito.verify(controlService).ensureUla();
        ArgumentCaptor<List<WireGuardPeer>> captor = ArgumentCaptor.forClass(List.class);
        Mockito.verify(peerSyncService).synchronize(captor.capture(), Mockito.eq(true), Mockito.eq(ULA));
        assertEquals(List.of(first, tenth, created), captor.getValue());
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
    }

    @Test
    void createPeerAllocatesFirstFreeAddress() throws Exception {
        WireGuardPeer first = peer(1, "10.13.13.2/32");
        WireGuardPeer gapAfter = peer(2, "10.13.13.4/32");
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(first, gapAfter));
        Mockito.when(dataSource.nextId(WireGuardPeer.class)).thenReturn(3);
        Mockito.when(dataSource.save(Mockito.any(WireGuardPeer.class), Mockito.eq(3)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        WireGuardPeer created = service(fakeWg).createPeer("Tablet");
        assertEquals("10.13.13.3/32", created.getAllowedIp());
    }

    @Test
    void createPeerValidatesNameAndAddressExhaustion() {
        WireGuardPeerService service = service(fakeWg);
        assertThrows(IllegalArgumentException.class, () -> service.createPeer(null));
        assertThrows(IllegalArgumentException.class, () -> service.createPeer("  "));
        assertThrows(IllegalArgumentException.class, () -> service.createPeer("x".repeat(65)));
        assertThrows(IllegalArgumentException.class, () -> service.createPeer("bad\nname"));
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);

        List<WireGuardPeer> full = new ArrayList<>();
        for (int i = 2; i <= 254; i++) {
            full.add(peer(i, "10.13.13." + i + "/32"));
        }
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(full);
        assertThrows(IllegalStateException.class, () -> service.createPeer("Full"));
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(), Mockito.anyInt());
    }

    @Test
    void keyGenerationFailureDoesNotPersistOrSync() throws Exception {
        Path failingWg = createFakeWg(true);
        try {
            IllegalStateException exception = assertThrows(IllegalStateException.class,
                    () -> service(failingWg).createPeer("Phone"));
            assertTrue(exception.getMessage().contains("exit code 9"));
            Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(), Mockito.anyInt());
            Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);
        } finally {
            Files.deleteIfExists(failingWg);
        }
    }

    @Test
    void failedCreateSyncRollsBackPersistedAndRuntimeState() throws Exception {
        WireGuardPeer existing = peer(1, "10.13.13.2/32");
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));
        Mockito.when(dataSource.nextId(WireGuardPeer.class)).thenReturn(2);
        Mockito.when(dataSource.save(Mockito.any(WireGuardPeer.class), Mockito.eq(2)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        Mockito.doThrow(new IllegalStateException("sync failed"))
                .doNothing().when(peerSyncService).synchronize(Mockito.anyList(), Mockito.anyBoolean(), Mockito.any());

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service(fakeWg).createPeer("Phone"));
        assertTrue(exception.getMessage().contains("rollback was attempted"));
        Mockito.verify(dataSource).delete(WireGuardPeer.class, 2);
        Mockito.verify(peerSyncService, Mockito.times(2)).synchronize(Mockito.anyList(), Mockito.eq(false), Mockito.isNull());
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void saveFailureDoesNotSyncOrRollback() throws Exception {
        Mockito.when(dataSource.nextId(WireGuardPeer.class)).thenReturn(2);
        Mockito.when(dataSource.save(Mockito.any(WireGuardPeer.class), Mockito.eq(2))).thenReturn(null);
        assertThrows(IllegalStateException.class, () -> service(fakeWg).createPeer("Phone"));
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);
    }

    @Test
    void deletePeerRevokesRuntimeBeforePersistentDeleteAndRefreshesFirewall() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing, (WireGuardPeer) null);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));

        assertTrue(service(fakeWg).deletePeer(7));

        InOrder order = Mockito.inOrder(peerSyncService, dataSource, networkStateMachine);
        order.verify(peerSyncService).synchronize(Collections.emptyList(), false, null);
        order.verify(dataSource).delete(WireGuardPeer.class, 7);
        order.verify(dataSource).get(WireGuardPeer.class, 7);
        order.verify(networkStateMachine).updateFirewall();
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
    }

    @Test
    void missingPeerDeleteReturnsFalse() {
        Mockito.when(dataSource.get(WireGuardPeer.class, 404)).thenReturn(null);
        assertFalse(service(fakeWg).deletePeer(404));
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);
    }

    @Test
    void failedPersistentDeleteRestoresRuntimePeerSet() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));
        Mockito.doThrow(new IllegalStateException("redis delete failed"))
                .when(dataSource).delete(WireGuardPeer.class, 7);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service(fakeWg).deletePeer(7));
        assertTrue(exception.getMessage().contains("runtime rollback was attempted"));
        Mockito.verify(peerSyncService, Mockito.times(2)).synchronize(Mockito.anyList(), Mockito.eq(false), Mockito.isNull());
    }

    @Test
    void setLanAccessPersistsThenRefreshesFirewall() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.save(existing, 7)).thenReturn(existing);

        assertTrue(service(fakeWg).setLanAccess(7, true));
        assertTrue(existing.isAllowLanAccess());

        InOrder order = Mockito.inOrder(dataSource, networkStateMachine);
        order.verify(dataSource).save(existing, 7);
        order.verify(networkStateMachine).updateFirewall();
        Mockito.verifyNoInteractions(peerSyncService);
    }

    @Test
    void setLanAccessIdempotentPersistedPolicyOnlyRefreshesFirewall() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        existing.setAllowLanAccess(true);
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);

        assertTrue(service(fakeWg).setLanAccess(7, true));
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(), Mockito.anyInt());
        Mockito.verify(networkStateMachine).updateFirewall();
    }

    @Test
    void setLanAccessMissingPeerReturnsFalse() {
        Mockito.when(dataSource.get(WireGuardPeer.class, 404)).thenReturn(null);
        assertFalse(service(fakeWg).setLanAccess(404, true));
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);
    }

    @Test
    void failedFirewallRefreshRollsBackLanAccessPolicy() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.save(existing, 7)).thenReturn(existing);
        Mockito.doThrow(new IllegalStateException("firewall failed"))
                .doNothing().when(networkStateMachine).updateFirewall();

        assertThrows(IllegalStateException.class, () -> service(fakeWg).setLanAccess(7, true));
        assertFalse(existing.isAllowLanAccess());
        Mockito.verify(dataSource, Mockito.times(2)).save(existing, 7);
        Mockito.verify(networkStateMachine, Mockito.times(2)).updateFirewall();
    }

    @Test
    void setRoutingPersistsCanonicalMixedPolicyWithoutRestartingOrTouchingFirewall() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.save(existing, 7)).thenAnswer(invocation -> invocation.getArgument(0));

        assertTrue(service(fakeWg).setRouting(7,
                org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM,
                List.of("10.1.2.3/8", "fd00:0:0:1::5/64", "10.0.0.0/8")));

        assertEquals(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM,
                existing.getTunnelMode());
        assertEquals(List.of("10.0.0.0/8", "fd00:0:0:1::/64"), existing.getCustomAllowedIps());
        Mockito.verify(dataSource).save(existing, 7);
        Mockito.verifyNoInteractions(peerSyncService);
        Mockito.verifyNoInteractions(networkStateMachine);
    }

    @Test
    void setRoutingLanOnlyAndFullTunnelClearCustomList() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        existing.setTunnelMode(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM);
        existing.setCustomAllowedIps(List.of("10.0.0.0/8"));
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.save(existing, 7)).thenAnswer(invocation -> invocation.getArgument(0));

        assertTrue(service(fakeWg).setRouting(7,
                org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.LAN_ONLY, List.of()));
        assertEquals(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.LAN_ONLY,
                existing.getTunnelMode());
        assertTrue(existing.getCustomAllowedIps().isEmpty());
        assertTrue(service(fakeWg).setRouting(7,
                org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL, null));
        assertEquals(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL,
                existing.getTunnelMode());
        assertTrue(existing.getCustomAllowedIps().isEmpty());
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);
    }

    @Test
    void setRoutingValidatesInputBeforePersistingAndMissingPeerReturnsFalse() {
        WireGuardPeerService service = service(fakeWg);
        assertThrows(IllegalArgumentException.class, () -> service.setRouting(7, null, List.of()));
        assertThrows(IllegalArgumentException.class, () -> service.setRouting(7,
                org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM, List.of("bad")));
        assertThrows(IllegalArgumentException.class, () -> service.setRouting(7,
                org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL,
                List.of("10.0.0.0/8")));
        Mockito.verify(dataSource, Mockito.never()).get(WireGuardPeer.class, 7);
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(), Mockito.anyInt());
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);

        Mockito.when(dataSource.get(WireGuardPeer.class, 404)).thenReturn(null);
        assertFalse(service.setRouting(404,
                org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL, List.of()));
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(), Mockito.anyInt());
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);
    }

    @Test
    void setRoutingIdempotentPolicyDoesNotSaveOrRestart() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        assertTrue(service(fakeWg).setRouting(7,
                org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL, List.of()));
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(), Mockito.anyInt());
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);
    }

    @Test
    void failedSetRoutingSaveRestoresInMemoryPolicyAndThrows() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.save(existing, 7)).thenThrow(new IllegalStateException("redis down"));

        assertThrows(IllegalStateException.class, () -> service(fakeWg).setRouting(7,
                org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM,
                List.of("10.0.0.0/8")));
        assertEquals(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL,
                existing.getTunnelMode());
        assertTrue(existing.getCustomAllowedIps().isEmpty());
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);
    }

    @Test
    void reconcileUsesDataSourceAsSourceOfTruthAndWipeClearsSequence() {
        List<WireGuardPeer> peers = List.of(peer(1, "10.13.13.2/32"), peer(2, "10.13.13.3/32"));
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(peers);
        WireGuardPeerService service = service(fakeWg);
        service.reconcilePeers();
        Mockito.verify(peerSyncService).synchronize(peers, false, null);

        service.reconcilePeers(true, ULA);
        Mockito.verify(peerSyncService).synchronize(peers, true, ULA);

        service.deleteAllPeers();
        Mockito.verify(dataSource).deleteAll(WireGuardPeer.class);
        Mockito.verify(dataSource).setIdSequence(WireGuardPeer.class, 0);
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
    }

    @Test
    void deletePeerInRunningFullUsesDualStackSync() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        existing.setAllowedIp6("fd12:3456:789a:1::2/128");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing, (WireGuardPeer) null);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));
        Mockito.when(dataSource.getWireGuardIpv6State()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(ULA);

        assertTrue(service(fakeWg).deletePeer(7));
        Mockito.verify(peerSyncService).synchronize(Collections.emptyList(), true, ULA);
    }

    @Test
    void assignIpv6AddressesBackfillsValidatesAndPersistsDeterministicPeers() {
        WireGuardPeer missing = peer(1, "10.13.13.2/32");
        WireGuardPeer tenth = peer(2, "10.13.13.10/32");
        tenth.setAllowedIp6("fd12:3456:789a:1::10/128");
        WireGuardPeer wrong = peer(3, "10.13.13.254/32");
        wrong.setAllowedIp6("fd00::5/128");
        List<WireGuardPeer> peers = List.of(missing, tenth, wrong);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(peers);
        Mockito.when(dataSource.save(Mockito.any(WireGuardPeer.class), Mockito.anyInt()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service(fakeWg).assignIpv6Addresses(ULA);

        assertEquals("fd12:3456:789a:1::2/128", missing.getAllowedIp6());
        assertEquals("fd12:3456:789a:1::a/128", tenth.getAllowedIp6());
        assertEquals("fd12:3456:789a:1::fe/128", wrong.getAllowedIp6());
        Mockito.verify(dataSource).save(missing, 1);
        Mockito.verify(dataSource).save(tenth, 2);
        Mockito.verify(dataSource).save(wrong, 3);
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
    }

    @Test
    void assignIpv6AddressesIsIdempotentAndRollsBackFailedSave() {
        WireGuardPeer valid = peer(1, "10.13.13.2/32");
        valid.setAllowedIp6("fd12:3456:789a:1::2/128");
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(valid));
        service(fakeWg).assignIpv6Addresses(ULA);
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(), Mockito.anyInt());
        Mockito.verifyNoInteractions(dnsServer);

        WireGuardPeer missing = peer(2, "10.13.13.3/32");
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(missing));
        Mockito.when(dataSource.save(missing, 2)).thenReturn(null);
        assertThrows(IllegalStateException.class,
                () -> service(fakeWg).assignIpv6Addresses(ULA));
        assertEquals(null, missing.getAllowedIp6());
    }

    @Test
    void setDeviceBindingPersistsAndReconcilesRuntimeFirewallAndDns() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));
        Mockito.when(dataSource.save(existing, 7)).thenReturn(existing);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        Device device = new Device();
        device.setId("device:abc");
        Mockito.when(deviceService.getDeviceById("device:abc")).thenReturn(device);

        assertTrue(service(fakeWg, deviceService).setDeviceBinding(7, " device:abc "));

        assertEquals("device:abc", existing.getDeviceId());
        Mockito.verify(dataSource).save(existing, 7);
        Mockito.verify(peerSyncService).synchronize(List.of(existing), false, null);
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
    }

    @Test
    void setDeviceBindingUnknownDeviceAndDuplicateBindingAreRejectedWithoutMutation() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        WireGuardPeer other = peer(8, "10.13.13.3/32");
        other.setDeviceId("device:abc");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing, other));
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDeviceById("device:unknown")).thenReturn(null);
        Device device = new Device();
        device.setId("device:abc");
        Mockito.when(deviceService.getDeviceById("device:abc")).thenReturn(device);

        assertThrows(IllegalArgumentException.class,
                () -> service(fakeWg, deviceService).setDeviceBinding(7, "device:unknown"));
        assertThrows(IllegalStateException.class,
                () -> service(fakeWg, deviceService).setDeviceBinding(7, "device:abc"));
        assertEquals(null, existing.getDeviceId());
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(), Mockito.anyInt());
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine, dnsServer);
    }

    @Test
    void setDeviceBindingPersistenceFailureRollsBackInMemoryBinding() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        existing.setDeviceId("device:old");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));
        Mockito.when(dataSource.save(existing, 7)).thenThrow(new IllegalStateException("redis down"));
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDeviceById("device:new")).thenReturn(new Device());

        assertThrows(IllegalStateException.class,
                () -> service(fakeWg, deviceService).setDeviceBinding(7, "device:new"));
        assertEquals("device:old", existing.getDeviceId());
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine, dnsServer);
    }

    @Test
    void setDeviceBindingReconcileFailureStopsRuntimeFailClosed() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));
        Mockito.when(dataSource.save(existing, 7)).thenReturn(existing);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDeviceById("device:abc")).thenReturn(new Device());
        Mockito.doThrow(new IllegalStateException("sync failed"))
                .when(peerSyncService).synchronize(Mockito.anyList(), Mockito.anyBoolean(), Mockito.any());

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service(fakeWg, deviceService).setDeviceBinding(7, "device:abc"));

        assertTrue(exception.getMessage().contains("stopped fail-closed"));
        assertEquals("device:abc", existing.getDeviceId());
        Mockito.verify(controlService).stop();
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
    }

    @Test
    void setDeviceBindingReconcileFailureCallsServerFailClosedOutsidePeerLock() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));
        Mockito.when(dataSource.save(existing, 7)).thenReturn(existing);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(true);
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDeviceById("device:abc")).thenReturn(new Device());
        Mockito.doThrow(new IllegalStateException("sync failed"))
                .when(peerSyncService).synchronize(Mockito.anyList(), Mockito.anyBoolean(), Mockito.any());
        WireGuardServerService serverService = Mockito.mock(WireGuardServerService.class);
        java.util.concurrent.atomic.AtomicBoolean lockHeldDuringServerCall =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        WireGuardPeerService service = new WireGuardPeerService(dataSource, peerSyncService,
                networkStateMachine, fakeWg.toString(), controlService, dnsServer, deviceService,
                null, () -> serverService);
        Mockito.doAnswer(inv -> {
            lockHeldDuringServerCall.set(Thread.holdsLock(service));
            return null;
        }).when(serverService)
                .failClosedAfterAuthorizationReconcileFailure("authorization_reconcile_failed");

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.setDeviceBinding(7, "device:abc"));

        assertTrue(exception.getMessage().contains("stopped fail-closed"));
        assertFalse(lockHeldDuringServerCall.get(),
                "server fail-closed transition must run after releasing the peer monitor");
        Mockito.verify(serverService)
                .failClosedAfterAuthorizationReconcileFailure("authorization_reconcile_failed");
        Mockito.verify(controlService).stop();
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
    }

    @Test
    void setDeviceBindingWhileServerInactiveOnlyRefreshesDnsMapping() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        existing.setDeviceId("device:abc");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(existing);
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));
        Mockito.when(dataSource.save(existing, 7)).thenReturn(existing);
        Mockito.when(dataSource.getWireGuardServerState()).thenReturn(false);

        assertTrue(service(fakeWg, Mockito.mock(DeviceService.class)).setDeviceBinding(7, null));

        assertEquals(null, existing.getDeviceId());
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine);
    }

    @Test
    void createPeerRejectsUnknownAndAlreadyBoundDevicesWithTypedExceptions() {
        WireGuardPeer existing = peer(7, "10.13.13.2/32");
        existing.setDeviceId("device:bound");
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(existing));
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        Mockito.when(deviceService.getDeviceById("device:bound")).thenReturn(new Device());
        WireGuardPeerService service = service(fakeWg, deviceService);

        assertThrows(WireGuardPeerService.InvalidDeviceException.class,
                () -> service.createPeer("Phone", WireGuardExperimentMode.LITE, "device:unknown"));
        assertThrows(WireGuardPeerService.DeviceAlreadyBoundException.class,
                () -> service.createPeer("Phone", WireGuardExperimentMode.LITE, "device:bound"));
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(), Mockito.anyInt());
        Mockito.verifyNoInteractions(peerSyncService, networkStateMachine, dnsServer);
    }

    @Test
    void createPeerWithDeviceIdPersistsBindingAndSyncs() throws Exception {
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(Collections.emptyList());
        Mockito.when(dataSource.nextId(WireGuardPeer.class)).thenReturn(9);
        Mockito.when(dataSource.save(Mockito.any(WireGuardPeer.class), Mockito.eq(9)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        Device device = new Device();
        device.setId("device:abc");
        Mockito.when(deviceService.getDeviceById("device:abc")).thenReturn(device);

        WireGuardPeer created = service(fakeWg, deviceService).createPeer("Phone",
                WireGuardExperimentMode.LITE, "device:abc");

        assertEquals("device:abc", created.getDeviceId());
        ArgumentCaptor<List<WireGuardPeer>> captor = ArgumentCaptor.forClass(List.class);
        Mockito.verify(peerSyncService).synchronize(captor.capture(), Mockito.eq(false), Mockito.isNull());
        assertEquals(List.of(created), captor.getValue());
    }

    @Test
    void authorizedAndDeniedPeerCountsUseSelector() {
        List<WireGuardPeer> peers = List.of(peer(1, "10.13.13.2/32"), peer(2, "10.13.13.3/32"),
                peer(3, "10.13.13.4/32"));
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(peers);
        WireGuardAuthorizedRuntimePeerSelector selector = Mockito.mock(WireGuardAuthorizedRuntimePeerSelector.class);
        Mockito.when(selector.select(peers)).thenReturn(List.of(peers.get(0)));
        WireGuardPeerService service = new WireGuardPeerService(dataSource, peerSyncService,
                networkStateMachine, fakeWg.toString(), controlService, dnsServer, null, selector);

        assertEquals(1, service.countAuthorizedPeers());
        assertEquals(2, service.countDeniedPeers());
        assertEquals(List.of(peers.get(0)), service.getAuthorizedPeers());
    }

    @Test
    void reconcileAuthorizedRuntimeUsesRunningFullMode() {
        List<WireGuardPeer> peers = List.of(peer(1, "10.13.13.2/32"));
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(peers);
        Mockito.when(dataSource.getWireGuardIpv6State()).thenReturn(true);
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenReturn(ULA);

        service(fakeWg).reconcileAuthorizedRuntime();

        Mockito.verify(peerSyncService).synchronize(peers, true, ULA);
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(dnsServer).refreshWireGuardDnsState();
    }

    private WireGuardPeerService service(Path wg, DeviceService deviceService) {
        return new WireGuardPeerService(dataSource, peerSyncService, networkStateMachine,
                wg.toString(), controlService, dnsServer, deviceService, null);
    }

    private WireGuardPeerService service(Path wg) {
        return new WireGuardPeerService(dataSource, peerSyncService, networkStateMachine,
                wg.toString(), controlService, dnsServer);
    }

    private WireGuardPeer peer(int id, String allowedIp) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(id);
        peer.setName("Peer " + id);
        peer.setAllowedIp(allowedIp);
        peer.setPrivateKey(PRIVATE_KEY);
        peer.setPublicKey(PUBLIC_KEY);
        peer.setPresharedKey(PRESHARED_KEY);
        return peer;
    }

    private Path createFakeWg(boolean fail) throws IOException {
        Path script = Files.createTempFile("fake-wg-", ".sh");
        String body;
        if (fail) {
            body = "#!/bin/sh\necho fake failure >&2\nexit 9\n";
        } else {
            body = "#!/bin/sh\ncase \"$1\" in\n"
                    + "  genkey) printf '" + PRIVATE_KEY + "\\n' ;;\n"
                    + "  pubkey) cat >/dev/null; printf '" + PUBLIC_KEY + "\\n' ;;\n"
                    + "  genpsk) printf '" + PRESHARED_KEY + "\\n' ;;\n"
                    + "  *) exit 2 ;;\nesac\n";
        }
        Files.write(script, body.getBytes(StandardCharsets.UTF_8));
        try {
            Files.setPosixFilePermissions(script, Set.of(PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE));
        } catch (UnsupportedOperationException e) {
            assertTrue(script.toFile().setExecutable(true));
        }
        return script;
    }
}
