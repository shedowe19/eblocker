package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.http.backup.WireGuardServerBackup;
import org.eblocker.server.http.model.WireGuardIpv6Status;
import org.eblocker.server.http.model.WireGuardPreflightReport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardServerBackupTest {
    private static final String SERVER_PRIVATE_KEY = key("SERVERPRIVATEKEY");
    private static final String SERVER_PUBLIC_KEY = key("SERVERPUBLICKEY");
    private static final String PEER_PRIVATE_KEY = key("PEERPRIVATEKEY");
    private static final String PEER_PUBLIC_KEY = key("PEERPUBLICKEY");
    private static final String PEER_PRESHARED_KEY = key("PEERPRESHAREDKEY");
    private static final String ULA = "fd12:3456:789a:1::/64";

    @TempDir
    Path tempDir;

    private DataSource dataSource;
    private WireGuardPeerService peerService;
    private WireGuardServerControlService controlService;
    private NetworkStateMachine networkStateMachine;
    private DeveloperModeService developerModeService;
    private WireGuardPreflightService preflightService;
    private AtomicBoolean serverState;
    private AtomicBoolean ipv6State;
    private AtomicReference<String> prefixRef;
    private WireGuardServerService service;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = Mockito.mock(DataSource.class);
        peerService = Mockito.mock(WireGuardPeerService.class);
        controlService = Mockito.mock(WireGuardServerControlService.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        developerModeService = Mockito.mock(DeveloperModeService.class);
        preflightService = Mockito.mock(WireGuardPreflightService.class);
        Mockito.when(developerModeService.isActive()).thenReturn(true);
        serverState = new AtomicBoolean(false);
        ipv6State = new AtomicBoolean(false);
        prefixRef = new AtomicReference<>();
        Mockito.when(dataSource.getWireGuardServerState()).thenAnswer(inv -> serverState.get());
        Mockito.doAnswer(inv -> {
            serverState.set(inv.getArgument(0));
            return null;
        }).when(dataSource).setWireGuardServerState(Mockito.anyBoolean());
        Mockito.when(dataSource.getWireGuardIpv6State()).thenAnswer(inv -> ipv6State.get());
        Mockito.doAnswer(inv -> {
            ipv6State.set(inv.getArgument(0));
            return null;
        }).when(dataSource).setWireGuardIpv6State(Mockito.anyBoolean());
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenAnswer(inv -> prefixRef.get());
        Mockito.doAnswer(inv -> {
            prefixRef.set(inv.getArgument(0));
            return null;
        }).when(dataSource).setWireGuardIpv6Prefix(Mockito.anyString());
        Mockito.doAnswer(inv -> {
            prefixRef.set(null);
            return null;
        }).when(dataSource).deleteWireGuardIpv6Prefix();
        Mockito.when(controlService.getPublicKey()).thenReturn(SERVER_PUBLIC_KEY);
        Mockito.when(controlService.ensureUla()).thenReturn(ULA);
        Mockito.when(controlService.getUlaPrefix()).thenReturn(ULA);
        Mockito.when(controlService.exportPrivateKeyForBackup()).thenReturn(SERVER_PRIVATE_KEY);
        Mockito.when(preflightService.isFullIpv6Ready()).thenReturn(true);
        Mockito.when(preflightService.isWireGuardUlaAcceptable(Mockito.anyString())).thenReturn(true);
        Mockito.when(preflightService.getIpv6Status(Mockito.any())).thenAnswer(inv -> new WireGuardIpv6Status());
        service = new WireGuardServerService(dataSource, peerService, controlService,
                networkStateMachine, developerModeService, preflightService,
                new ObjectMapper(), tempDir.toString());
    }

    @Test
    void exportBackupStateCapturesFullServerState() {
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "vpn.example.test"));
        Mockito.when(dataSource.getAll(WireGuardPeer.class)).thenReturn(List.of(peer(5)));
        Mockito.when(dataSource.getIdSequence(WireGuardPeer.class)).thenReturn(9);

        WireGuardServerBackup backup = service.exportBackupState();

        assertEquals("AUS", backup.getMode());
        assertEquals(WireGuardEndpointType.FIXED_IP, backup.getEndpoint().getType());
        assertEquals("vpn.example.test", backup.getEndpoint().getHost());
        assertEquals(SERVER_PRIVATE_KEY, backup.getPrivateKey());
        assertEquals(SERVER_PUBLIC_KEY, backup.getPublicKey());
        assertEquals(ULA, backup.getUlaPrefix());
        assertEquals(9, backup.getPeerIdSequence());
        assertEquals(1, backup.getPeers().size());
        WireGuardPeer exportedPeer = backup.getPeers().get(0);
        assertEquals(5, exportedPeer.getId());
        assertEquals("Laptop", exportedPeer.getName());
        assertEquals(PEER_PRIVATE_KEY, exportedPeer.getPrivateKey());
        assertEquals(PEER_PUBLIC_KEY, exportedPeer.getPublicKey());
        assertEquals(PEER_PRESHARED_KEY, exportedPeer.getPresharedKey());
        assertEquals("10.13.13.5/32", exportedPeer.getAllowedIp());
        assertEquals("fd12:3456:789a:1::5/128", exportedPeer.getAllowedIp6());
        assertEquals("dev-1", exportedPeer.getDeviceId());
        assertTrue(exportedPeer.isAllowLanAccess());
        assertEquals(WireGuardTunnelMode.LAN_ONLY, exportedPeer.getTunnelMode());
    }

    @Test
    void restoreQuiescesRuntimeBeforeApplyingAndRestoresFullStateWithRestart() throws Exception {
        WireGuardServerBackup backup = backup(WireGuardExperimentMode.FULL);
        backup.setPeers(new ArrayList<>(List.of(peer(5))));
        backup.setPeerIdSequence(9);

        service.restoreBackupState(backup);

        InOrder order = Mockito.inOrder(controlService, peerService, dataSource);
        order.verify(controlService).stop();
        order.verify(controlService).clearPrivateKey();
        order.verify(peerService).deleteAllPeers();
        order.verify(dataSource).delete(WireGuardEndpointConfig.class);
        order.verify(controlService).restorePrivateKeyForBackup(SERVER_PRIVATE_KEY);
        order.verify(controlService).restoreUlaPrefixForBackup(ULA);
        order.verify(dataSource).deleteAll(WireGuardPeer.class);
        order.verify(peerService).reconcilePeers(true, ULA);
        order.verify(controlService).start(true);
        Mockito.verify(networkStateMachine, Mockito.atLeast(2)).updateFirewall();

        assertEquals(WireGuardExperimentMode.FULL, service.getMode());
        assertTrue(serverState.get());
        assertTrue(ipv6State.get());
        assertEquals(ULA, prefixRef.get());
        assertTrue(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
        JsonNode modeFile = new ObjectMapper().readTree(
                Files.readAllBytes(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
        assertEquals("FULL", modeFile.get("mode").asText());

        ArgumentCaptor<WireGuardPeer> savedPeer = ArgumentCaptor.forClass(WireGuardPeer.class);
        Mockito.verify(dataSource).save(savedPeer.capture(), Mockito.eq(5));
        WireGuardPeer restoredPeer = savedPeer.getValue();
        assertEquals(5, restoredPeer.getId());
        assertEquals("Laptop", restoredPeer.getName());
        assertEquals(PEER_PRIVATE_KEY, restoredPeer.getPrivateKey());
        assertEquals(PEER_PUBLIC_KEY, restoredPeer.getPublicKey());
        assertEquals(PEER_PRESHARED_KEY, restoredPeer.getPresharedKey());
        assertEquals("10.13.13.5/32", restoredPeer.getAllowedIp());
        assertEquals("fd12:3456:789a:1::5/128", restoredPeer.getAllowedIp6());
        assertEquals("dev-1", restoredPeer.getDeviceId());
        assertTrue(restoredPeer.isAllowLanAccess());
        assertEquals(WireGuardTunnelMode.LAN_ONLY, restoredPeer.getTunnelMode());
        Mockito.verify(dataSource).setIdSequence(WireGuardPeer.class, 9);
        ArgumentCaptor<WireGuardEndpointConfig> endpoint = ArgumentCaptor.forClass(WireGuardEndpointConfig.class);
        Mockito.verify(dataSource).save(endpoint.capture());
        assertEquals("vpn.example.test", endpoint.getValue().getHost());
        Mockito.verify(peerService).assignIpv6Addresses(ULA);
        Mockito.verify(peerService).refreshPeerDnsMapping();
    }

    @Test
    void revocationDuringRestoreReconcilesAgainAfterStateTrueAndBeforeFirewall() {
        java.util.concurrent.atomic.AtomicInteger reconciles = new java.util.concurrent.atomic.AtomicInteger();
        Mockito.doAnswer(inv -> {
            reconciles.incrementAndGet();
            return null;
        }).when(peerService).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        Mockito.when(peerService.getLastAppliedAuthorizationSignature())
                .thenAnswer(inv -> reconciles.get() <= 1 ? "allowed" : "denied");
        Mockito.when(peerService.currentAuthorizationSignature()).thenReturn("denied");

        service.restoreBackupState(backup(WireGuardExperimentMode.FULL));

        assertTrue(serverState.get());
        assertTrue(ipv6State.get());
        InOrder order = Mockito.inOrder(controlService, peerService, networkStateMachine);
        order.verify(peerService).reconcilePeers(true, ULA);
        order.verify(controlService).start(true);
        order.verify(peerService).reconcilePeers(true, ULA);
        order.verify(networkStateMachine).updateFirewall();
        order.verify(peerService).refreshPeerDnsMapping();
        Mockito.verify(peerService, Mockito.times(2)).reconcilePeers(true, ULA);
    }

    @Test
    void revokedPeersStayDeletedAndIdSequenceIsPreserved() {
        WireGuardServerBackup backup = backup(WireGuardExperimentMode.LITE);
        backup.setUlaPrefix(null);
        backup.setPeers(new ArrayList<>(List.of(peer(2))));
        backup.setPeerIdSequence(12);

        service.restoreBackupState(backup);

        Mockito.verify(peerService).deleteAllPeers();
        Mockito.verify(dataSource).deleteAll(WireGuardPeer.class);
        Mockito.verify(dataSource).save(Mockito.any(WireGuardPeer.class), Mockito.eq(2));
        Mockito.verify(dataSource, Mockito.never()).save(Mockito.any(WireGuardPeer.class), Mockito.eq(5));
        Mockito.verify(dataSource).setIdSequence(WireGuardPeer.class, 12);
        Mockito.verify(peerService).reconcilePeers(false, null);
        Mockito.verify(controlService).start(false);
        assertFalse(ipv6State.get());
        assertTrue(serverState.get());
    }

    @Test
    void restoreWhenDeveloperInactivePersistsIntentButDoesNotStartRuntime() throws Exception {
        Mockito.when(developerModeService.isActive()).thenReturn(false);

        service.restoreBackupState(backup(WireGuardExperimentMode.FULL));

        assertEquals(WireGuardExperimentMode.FULL, service.getMode());
        assertFalse(serverState.get());
        assertFalse(ipv6State.get());
        assertTrue(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(peerService, Mockito.never()).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void restoreStartFailureLeavesAusWithNoStaleRuntimeOrState() throws Exception {
        Mockito.doThrow(new IllegalStateException("start failed")).when(controlService).start(true);

        service.restoreBackupState(backup(WireGuardExperimentMode.FULL));

        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(serverState.get());
        assertFalse(ipv6State.get());
        assertNull(prefixRef.get());
        assertFalse(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
        assertEquals("restore_start_failed", service.getStatus().getLastError());
        Mockito.verify(controlService, Mockito.atLeast(2)).stop();
        Mockito.verify(controlService, Mockito.atLeast(2)).clearPrivateKey();
        Mockito.verify(peerService, Mockito.atLeast(1)).deleteAllPeers();
        Mockito.verify(dataSource, Mockito.atLeastOnce()).delete(WireGuardEndpointConfig.class);
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void restoreRejectsInvalidBackupBeforeAnyMutation() {
        WireGuardServerBackup missingUla = backup(WireGuardExperimentMode.FULL);
        missingUla.setUlaPrefix(null);
        assertThrows(IllegalArgumentException.class, () -> service.restoreBackupState(missingUla));

        WireGuardServerBackup invalidPeerKey = backup(WireGuardExperimentMode.LITE);
        invalidPeerKey.setUlaPrefix(null);
        invalidPeerKey.getPeers().get(0).setPrivateKey("not-a-key");
        assertThrows(IllegalArgumentException.class, () -> service.restoreBackupState(invalidPeerKey));

        WireGuardServerBackup duplicateIp = backup(WireGuardExperimentMode.LITE);
        duplicateIp.setUlaPrefix(null);
        duplicateIp.getPeers().add(peer(6));
        duplicateIp.getPeers().get(1).setAllowedIp("10.13.13.5/32");
        assertThrows(IllegalArgumentException.class, () -> service.restoreBackupState(duplicateIp));

        WireGuardServerBackup invalidMode = backup(WireGuardExperimentMode.LITE);
        invalidMode.setMode("BOGUS");
        assertThrows(IllegalArgumentException.class, () -> service.restoreBackupState(invalidMode));

        Mockito.verifyNoInteractions(controlService, peerService, dataSource, networkStateMachine);
    }

    @Test
    void bootAfterRestoreStartsFullDualStackRuntime() throws Exception {
        Mockito.when(developerModeService.isActive()).thenReturn(false);
        service.restoreBackupState(backup(WireGuardExperimentMode.FULL));
        assertFalse(serverState.get());
        assertEquals(WireGuardExperimentMode.FULL, service.getMode());
        Mockito.clearInvocations(controlService, peerService, networkStateMachine);

        Mockito.when(developerModeService.isActive()).thenReturn(true);
        service.init();

        assertEquals(WireGuardExperimentMode.FULL, service.getMode());
        assertTrue(serverState.get());
        assertTrue(ipv6State.get());
        Mockito.verify(controlService).ensureUla();
        Mockito.verify(peerService).assignIpv6Addresses(ULA);
        Mockito.verify(peerService).reconcilePeers(true, ULA);
        Mockito.verify(controlService).start(true);
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void restoreRejectsHelperIncompatibleUlaBeforeTeardownAndPreservesExistingState() throws Exception {
        serverState.set(true);
        ipv6State.set(true);
        prefixRef.set(ULA);
        Path modeFile = tempDir.resolve(WireGuardServerService.MODE_FILE_NAME);
        Files.writeString(modeFile, "{\"mode\":\"FULL\"}", StandardCharsets.UTF_8);

        WireGuardServerBackup compressed = backup(WireGuardExperimentMode.FULL);
        compressed.setUlaPrefix("fd12::/64");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.restoreBackupState(compressed));
        assertTrue(error.getMessage().toLowerCase().contains("helper"), error.getMessage());

        WireGuardServerBackup zeroHextets = backup(WireGuardExperimentMode.LITE);
        zeroHextets.setUlaPrefix("fd12:0:0:0::/64");
        assertThrows(IllegalArgumentException.class, () -> service.restoreBackupState(zeroHextets));

        assertTrue(serverState.get());
        assertTrue(ipv6State.get());
        assertEquals(ULA, prefixRef.get());
        assertTrue(Files.exists(modeFile));
        Mockito.verifyNoInteractions(controlService, peerService, dataSource, networkStateMachine);
    }

    @Test
    void restoreRejectsOverlappingUlaBeforeTeardownForActiveInactiveAndPrereqFailure() {
        Mockito.when(preflightService.isWireGuardUlaAcceptable(Mockito.anyString())).thenReturn(false);
        serverState.set(true);
        ipv6State.set(true);
        prefixRef.set(ULA);

        // LITE, Developer active
        assertThrows(IllegalArgumentException.class,
                () -> service.restoreBackupState(backup(WireGuardExperimentMode.LITE)));
        // FULL, Developer inactive
        Mockito.when(developerModeService.isActive()).thenReturn(false);
        assertThrows(IllegalArgumentException.class,
                () -> service.restoreBackupState(backup(WireGuardExperimentMode.FULL)));
        // FULL, Developer active but IPv6 prerequisites missing
        Mockito.when(developerModeService.isActive()).thenReturn(true);
        Mockito.when(preflightService.isFullIpv6Ready()).thenReturn(false);
        assertThrows(IllegalArgumentException.class,
                () -> service.restoreBackupState(backup(WireGuardExperimentMode.FULL)));
        // AUS with stored ULA is validated too
        assertThrows(IllegalArgumentException.class,
                () -> service.restoreBackupState(backup(WireGuardExperimentMode.AUS)));

        assertTrue(serverState.get());
        assertTrue(ipv6State.get());
        assertEquals(ULA, prefixRef.get());
        Mockito.verifyNoInteractions(controlService, peerService, dataSource, networkStateMachine);
    }

    @Test
    void restoreAcceptsCanonicalHelperCompatibleUla() {
        WireGuardServerBackup backup = backup(WireGuardExperimentMode.FULL);
        backup.setUlaPrefix("FD12:3456:789A:0001::/64");
        service.restoreBackupState(backup);
        assertTrue(serverState.get());
        assertTrue(ipv6State.get());
        assertEquals(ULA, prefixRef.get());
        Mockito.verify(controlService).restoreUlaPrefixForBackup(ULA);
    }

    @Test
    void restoreNullBackupWipesState() {
        service.restoreBackupState(null);
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(serverState.get());
        assertFalse(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
        Mockito.verify(controlService).stop();
        Mockito.verify(controlService).clearPrivateKey();
        Mockito.verify(peerService).deleteAllPeers();
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void fullRestoreFailClosedOnMissingIpv6PrerequisitesKeepsModeAndDoesNotStart() {
        Mockito.when(preflightService.isFullIpv6Ready()).thenReturn(false);

        service.restoreBackupState(backup(WireGuardExperimentMode.FULL));

        assertEquals(WireGuardExperimentMode.FULL, service.getMode());
        assertFalse(serverState.get());
        assertFalse(ipv6State.get());
        assertEquals("ipv6_prerequisites_missing", service.getStatus().getLastError());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    private WireGuardServerBackup backup(WireGuardExperimentMode mode) {
        WireGuardServerBackup backup = new WireGuardServerBackup();
        backup.setMode(mode.name());
        backup.setEndpoint(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "vpn.example.test"));
        backup.setPrivateKey(SERVER_PRIVATE_KEY);
        backup.setPublicKey(SERVER_PUBLIC_KEY);
        backup.setUlaPrefix(ULA);
        backup.setPeers(new ArrayList<>(List.of(peer(5))));
        backup.setPeerIdSequence(5);
        return backup;
    }

    private WireGuardPeer peer(int id) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(id);
        peer.setName("Laptop");
        peer.setPrivateKey(PEER_PRIVATE_KEY);
        peer.setPublicKey(PEER_PUBLIC_KEY);
        peer.setPresharedKey(PEER_PRESHARED_KEY);
        peer.setAllowedIp("10.13.13." + id + "/32");
        peer.setAllowedIp6("fd12:3456:789a:1::" + Integer.toHexString(id) + "/128");
        peer.setDeviceId("dev-1");
        peer.setAllowLanAccess(true);
        peer.setTunnelMode(WireGuardTunnelMode.LAN_ONLY);
        peer.setCustomAllowedIps(new ArrayList<>());
        return peer;
    }

    private static String key(String prefix) {
        return prefix + "A".repeat(43 - prefix.length()) + "=";
    }
}
