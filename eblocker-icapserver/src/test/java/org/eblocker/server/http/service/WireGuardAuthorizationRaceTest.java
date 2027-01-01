package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.http.backup.WireGuardServerBackup;
import org.eblocker.server.http.model.WireGuardPreflightReport;
import org.eblocker.server.http.model.WireGuardServerStatusView;
import org.eblocker.server.http.model.WireGuardStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

/**
 * Concurrency regression tests for the PR #148 review findings: an
 * authorization revocation racing server enable/restore must not leave the
 * revoked bound peer in the wg0 runtime config, firewall or DNS state.
 */
class WireGuardAuthorizationRaceTest {

    private static final String ULA = "fd12:3456:789a:1::/64";
    private static final String COMMAND = "wireguard-server-control";

    @TempDir
    Path tempDir;

    private DataSource dataSource;
    private DeviceService deviceService;
    private UserService userService;
    private NetworkStateMachine networkStateMachine;
    private EblockerDnsServer dnsServer;
    private WireGuardServerControlService controlService;
    private DeveloperModeService developerModeService;
    private WireGuardPreflightService preflightService;
    private ScriptRunner scriptRunner;

    private final List<WireGuardPeer> persistedPeers = new CopyOnWriteArrayList<>();
    private final AtomicBoolean serverState = new AtomicBoolean(false);
    private final AtomicBoolean ipv6State = new AtomicBoolean(false);
    private final AtomicReference<String> ulaRef = new AtomicReference<>(ULA);
    private final AtomicReference<String> latestWg0Config = new AtomicReference<>("");

    private Device deviceA;
    private Device deviceB;
    private WireGuardPeer peerA;
    private WireGuardPeer peerB;
    private WireGuardPeerService peerService;
    private WireGuardAuthorizationManagementService managementService;
    private WireGuardServerService serverService;
    private final AtomicReference<WireGuardServerService> serverRef = new AtomicReference<>();

    @BeforeEach
    void setUp() throws Exception {
        dataSource = Mockito.mock(DataSource.class);
        deviceService = Mockito.mock(DeviceService.class);
        userService = Mockito.mock(UserService.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        dnsServer = Mockito.mock(EblockerDnsServer.class);
        controlService = Mockito.mock(WireGuardServerControlService.class);
        developerModeService = Mockito.mock(DeveloperModeService.class);
        preflightService = Mockito.mock(WireGuardPreflightService.class);
        scriptRunner = Mockito.mock(ScriptRunner.class);

        Mockito.when(developerModeService.isActive()).thenReturn(true);
        Mockito.when(controlService.ensureUla()).thenReturn(ULA);
        Mockito.when(controlService.getPublicKey()).thenReturn(serverPublicKey());
        Mockito.when(controlService.getStatus()).thenReturn(new WireGuardStatus("wg0", "active", "up", 1, ""));
        Mockito.when(preflightService.isFullIpv6Ready()).thenReturn(true);
        Mockito.when(preflightService.isWireGuardUlaAcceptable(anyString())).thenReturn(true);
        WireGuardPreflightReport report = new WireGuardPreflightReport();
        report.setPassed(true);
        report.setBlocked(false);
        Mockito.when(preflightService.evaluate(any(), any())).thenReturn(report);
        Mockito.when(preflightService.getIpv6Status(any()))
                .thenReturn(new org.eblocker.server.http.model.WireGuardIpv6Status());

        Mockito.when(dataSource.getWireGuardServerState()).thenAnswer(inv -> serverState.get());
        Mockito.doAnswer(inv -> {
            serverState.set(inv.getArgument(0));
            return null;
        }).when(dataSource).setWireGuardServerState(anyBoolean());
        Mockito.when(dataSource.getWireGuardIpv6State()).thenAnswer(inv -> ipv6State.get());
        Mockito.doAnswer(inv -> {
            ipv6State.set(inv.getArgument(0));
            return null;
        }).when(dataSource).setWireGuardIpv6State(anyBoolean());
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenAnswer(inv -> ulaRef.get());
        Mockito.doAnswer(inv -> {
            ulaRef.set(inv.getArgument(0));
            return null;
        }).when(dataSource).setWireGuardIpv6Prefix(anyString());
        Mockito.doAnswer(inv -> {
            ulaRef.set(null);
            return null;
        }).when(dataSource).deleteWireGuardIpv6Prefix();
        Mockito.when(dataSource.getAll(WireGuardPeer.class))
                .thenAnswer(inv -> new ArrayList<>(persistedPeers));
        Mockito.when(dataSource.get(WireGuardPeer.class, 1)).thenAnswer(inv -> findPeer(1));
        Mockito.when(dataSource.get(WireGuardPeer.class, 2)).thenAnswer(inv -> findPeer(2));
        Mockito.doAnswer(inv -> {
            WireGuardPeer peer = inv.getArgument(0);
            persistedPeers.removeIf(existing -> existing.getId() == peer.getId());
            persistedPeers.add(peer);
            return peer;
        }).when(dataSource).save(Mockito.any(WireGuardPeer.class), anyInt());
        Mockito.doAnswer(inv -> {
            persistedPeers.clear();
            return null;
        }).when(dataSource).deleteAll(WireGuardPeer.class);
        Mockito.doAnswer(inv -> {
            persistedPeers.removeIf(existing -> existing.getId() == (Integer) inv.getArgument(1));
            return null;
        }).when(dataSource).delete(eq(WireGuardPeer.class), anyInt());
        Mockito.when(dataSource.getIdSequence(WireGuardPeer.class)).thenReturn(2);

        deviceA = device("device:A", "192.168.1.10", 10, true);
        deviceB = device("device:B", "192.168.1.11", 20, true);
        Mockito.when(deviceService.getDeviceById("device:A")).thenReturn(deviceA);
        Mockito.when(deviceService.getDeviceById("device:B")).thenReturn(deviceB);
        Mockito.doAnswer(inv -> {
            Device device = inv.getArgument(0);
            device.setWireGuardEnabled(inv.getArgument(1));
            return null;
        }).when(deviceService).updateWireGuardAuthorization(Mockito.any(Device.class), anyBoolean());
        Mockito.when(userService.getUserById(10)).thenReturn(systemUser(10, "device:A"));
        Mockito.when(userService.getUserById(20)).thenReturn(systemUser(20, "device:B"));
        Mockito.when(userService.setWireGuardEnabled(anyInt(), anyBoolean())).thenAnswer(inv -> {
            int id = inv.getArgument(0);
            boolean enabled = inv.getArgument(1);
            UserModule user = userService.getUserById(id);
            if (user != null) {
                user.setWireGuardEnabled(enabled);
            }
            return user;
        });

        peerA = peer(1, "A", "device:A", "10.13.13.2/32", "fd12:3456:789a:1::2/128");
        peerB = peer(2, "B", "device:B", "10.13.13.3/32", "fd12:3456:789a:1::3/128");
        persistedPeers.add(peerA);
        persistedPeers.add(peerB);

        Mockito.when(scriptRunner.runScript(eq(COMMAND), eq("apply-peers"), anyString(), anyString()))
                .thenAnswer(inv -> {
                    Path peerFile = Path.of(inv.getArgument(2, String.class));
                    latestWg0Config.set(Files.readString(peerFile, StandardCharsets.UTF_8));
                    return 0;
                });

        WireGuardAuthorizationService authorizationService =
                new WireGuardAuthorizationService(dataSource, userService);
        WireGuardAuthorizedRuntimePeerSelector selector =
                new WireGuardAuthorizedRuntimePeerSelector(deviceService, authorizationService);
        WireGuardPeerSyncService peerSyncService = new WireGuardPeerSyncService(
                scriptRunner, COMMAND, tempDir, selector);
        peerService = new WireGuardPeerService(dataSource, peerSyncService, networkStateMachine,
                "/usr/bin/wg", controlService, dnsServer, deviceService, selector, serverRef::get);
        serverService = new WireGuardServerService(dataSource, peerService, controlService,
                networkStateMachine, developerModeService, preflightService, new ObjectMapper(),
                tempDir.toString());
        serverRef.set(serverService);
        managementService = new WireGuardAuthorizationManagementService(dataSource, deviceService,
                userService, authorizationService, selector, peerService, controlService,
                networkStateMachine, serverService);
    }

    @AfterEach
    void tearDown() {
        persistedPeers.clear();
    }

    @Test
    void revocationDuringEnableIsReconciledAndDeniedPeerAbsentFromWg0() throws Exception {
        CountDownLatch startEntered = new CountDownLatch(1);
        CountDownLatch releaseStart = new CountDownLatch(1);
        Mockito.doAnswer(inv -> {
            startEntered.countDown();
            if (!releaseStart.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("start latch timeout");
            }
            return null;
        }).when(controlService).start(false);

        AtomicReference<Throwable> serverFailure = new AtomicReference<>();
        AtomicReference<Throwable> revokeFailure = new AtomicReference<>();
        Thread serverThread = new Thread(() -> {
            try {
                serverService.applyMode(WireGuardExperimentMode.LITE, true);
            } catch (Throwable t) {
                serverFailure.set(t);
            }
        }, "wg-enable");
        serverThread.start();
        assertTrue(startEntered.await(5, TimeUnit.SECONDS));

        Thread revokeThread = new Thread(() -> {
            try {
                managementService.setDeviceAuthorization("device:B", false);
            } catch (Throwable t) {
                revokeFailure.set(t);
            }
        }, "wg-revoke");
        revokeThread.start();
        waitUntilBlocked(revokeThread);
        assertTrue(deviceB.isWireGuardEnabled(), "revocation must wait for server start lock");
        releaseStart.countDown();

        serverThread.join(5000);
        revokeThread.join(5000);
        assertFalse(serverThread.isAlive());
        assertFalse(revokeThread.isAlive());
        if (serverFailure.get() != null) {
            throw new AssertionError(serverFailure.get());
        }
        if (revokeFailure.get() != null) {
            throw new AssertionError(revokeFailure.get());
        }

        assertFalse(deviceB.isWireGuardEnabled());
        assertTrue(deviceA.isWireGuardEnabled());
        assertTrue(serverService.getStatus().isEnabled());
        assertTrue(serverService.getStatus().getLastError() == null);
        assertRuntimeContainsOnlyPeerA();
        Mockito.verify(networkStateMachine, Mockito.atLeast(2)).updateFirewall();
        Mockito.verify(dnsServer, Mockito.atLeast(2)).refreshWireGuardDnsState();
    }

    @Test
    void revocationDuringRestoreIsReconciledAndDeniedPeerAbsentFromWg0() throws Exception {
        persistedPeers.clear();
        WireGuardServerBackup backup = backup();
        CountDownLatch startEntered = new CountDownLatch(1);
        CountDownLatch releaseStart = new CountDownLatch(1);
        Mockito.doAnswer(inv -> {
            startEntered.countDown();
            if (!releaseStart.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("start latch timeout");
            }
            return null;
        }).when(controlService).start(true);

        AtomicReference<Throwable> restoreFailure = new AtomicReference<>();
        AtomicReference<Throwable> revokeFailure = new AtomicReference<>();
        Thread restoreThread = new Thread(() -> {
            try {
                serverService.restoreBackupState(backup);
            } catch (Throwable t) {
                restoreFailure.set(t);
            }
        }, "wg-restore");
        restoreThread.start();
        assertTrue(startEntered.await(5, TimeUnit.SECONDS));

        Thread revokeThread = new Thread(() -> {
            try {
                managementService.setDeviceAuthorization("device:B", false);
            } catch (Throwable t) {
                revokeFailure.set(t);
            }
        }, "wg-restore-revoke");
        revokeThread.start();
        waitUntilBlocked(revokeThread);
        assertTrue(deviceB.isWireGuardEnabled(), "revocation must wait for restore start lock");
        releaseStart.countDown();

        restoreThread.join(5000);
        revokeThread.join(5000);
        assertFalse(restoreThread.isAlive());
        assertFalse(revokeThread.isAlive());
        if (restoreFailure.get() != null) {
            throw new AssertionError(restoreFailure.get());
        }
        if (revokeFailure.get() != null) {
            throw new AssertionError(revokeFailure.get());
        }

        assertTrue(serverState.get());
        assertTrue(serverService.getStatus().isEnabled());
        assertFalse(deviceB.isWireGuardEnabled());
        assertTrue(deviceA.isWireGuardEnabled());
        assertRuntimeContainsOnlyPeerA();
        Mockito.verify(networkStateMachine, Mockito.atLeast(2)).updateFirewall();
        Mockito.verify(dnsServer, Mockito.atLeast(2)).refreshWireGuardDnsState();
    }

    @Test
    void reconcileFailureDuringAuthorizationChangeMakesServerStateConsistentAndReenableable() throws Exception {
        serverService.applyMode(WireGuardExperimentMode.LITE, true);
        assertTrue(serverService.getStatus().isEnabled());
        Mockito.when(scriptRunner.runScript(eq(COMMAND), eq("apply-peers"), anyString(), anyString()))
                .thenReturn(1);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> managementService.setDeviceAuthorization("device:B", false));

        assertTrue(exception.getMessage().contains("stopped fail-closed"));
        assertFalse(deviceB.isWireGuardEnabled());
        assertTrue(deviceA.isWireGuardEnabled());
        WireGuardServerStatusView failed = serverService.getStatus();
        assertEquals(WireGuardExperimentMode.AUS, serverService.getMode());
        assertFalse(failed.isEnabled());
        assertEquals("AUS", failed.getMode());
        assertEquals("authorization_reconcile_failed", failed.getLastError());
        assertFalse(serverService.isProviderActivationBlocked());
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"AUS\""));
        Mockito.verify(controlService, Mockito.atLeastOnce()).stop();

        Mockito.reset(scriptRunner);
        Mockito.when(scriptRunner.runScript(eq(COMMAND), eq("apply-peers"), anyString(), anyString()))
                .thenAnswer(inv -> {
                    Path peerFile = Path.of(inv.getArgument(2, String.class));
                    latestWg0Config.set(Files.readString(peerFile, StandardCharsets.UTF_8));
                    return 0;
                });
        WireGuardServerStatusView restarted = serverService.applyMode(WireGuardExperimentMode.LITE, true);

        assertEquals("LITE", restarted.getMode());
        assertTrue(restarted.isEnabled());
        assertNull(restarted.getLastError());
        assertRuntimeContainsOnlyPeerA();
    }

    @Test
    void peerBindingReconcileFailureTransitionsServerFailClosedAndAllowsReapply() throws Exception {
        serverService.applyMode(WireGuardExperimentMode.LITE, true);
        assertTrue(serverService.getStatus().isEnabled());
        // Simulate both the peer sync failure and a stop failure so the
        // firewall/DNS refresh must not keep treating the server as active.
        Mockito.doThrow(new IllegalStateException("stop failed")).when(controlService).stop();
        Mockito.when(scriptRunner.runScript(eq(COMMAND), eq("apply-peers"), anyString(), anyString()))
                .thenReturn(1);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> peerService.setDeviceBinding(1, null));

        assertTrue(exception.getMessage().contains("stopped fail-closed"));
        assertNull(findPeer(1).getDeviceId());
        WireGuardServerStatusView failed = serverService.getStatus();
        assertEquals(WireGuardExperimentMode.AUS, serverService.getMode());
        assertFalse(failed.isEnabled());
        assertEquals("AUS", failed.getMode());
        assertEquals("authorization_reconcile_failed", failed.getLastError());
        assertFalse(serverService.isProviderActivationBlocked());
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"AUS\""));
        Mockito.verify(controlService, Mockito.atLeastOnce()).stop();
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
        Mockito.verify(dnsServer, Mockito.atLeastOnce()).refreshWireGuardDnsState();

        Mockito.doNothing().when(controlService).stop();
        Mockito.reset(scriptRunner);
        Mockito.when(scriptRunner.runScript(eq(COMMAND), eq("apply-peers"), anyString(), anyString()))
                .thenAnswer(inv -> {
                    Path peerFile = Path.of(inv.getArgument(2, String.class));
                    latestWg0Config.set(Files.readString(peerFile, StandardCharsets.UTF_8));
                    return 0;
                });
        WireGuardServerStatusView restarted = serverService.applyMode(WireGuardExperimentMode.LITE, true);

        assertEquals("LITE", restarted.getMode());
        assertTrue(restarted.isEnabled());
        assertNull(restarted.getLastError());
        assertTrue(latestWg0Config.get().contains(peerA.getPublicKey()));
        assertTrue(latestWg0Config.get().contains(peerB.getPublicKey()));
    }

    private void assertRuntimeContainsOnlyPeerA() {
        String config = latestWg0Config.get();
        assertNotNull(config);
        assertTrue(config.contains(peerA.getPublicKey()), config);
        assertTrue(config.contains("10.13.13.2/32"), config);
        assertFalse(config.contains(peerB.getPublicKey()), config);
        assertFalse(config.contains("10.13.13.3/32"), config);
        List<WireGuardPeer> authorized = peerService.getAuthorizedPeers();
        assertTrue(authorized.stream().anyMatch(peer -> peer.getId() == 1));
        assertFalse(authorized.stream().anyMatch(peer -> peer.getId() == 2));
        assertTrue(peerService.getLastAppliedAuthorizationSignature()
                .equals(peerService.currentAuthorizationSignature()));
    }

    private void waitUntilBlocked(Thread thread) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline) {
            if (thread.getState() == Thread.State.BLOCKED) {
                return;
            }
            if (!thread.isAlive()) {
                throw new AssertionError("revocation thread finished before lock release");
            }
            Thread.sleep(5);
        }
        throw new AssertionError("revocation thread did not block on the peer lock, state=" + thread.getState());
    }

    private WireGuardPeer findPeer(int id) {
        return persistedPeers.stream().filter(peer -> peer.getId() == id).findFirst().orElse(null);
    }

    private WireGuardServerBackup backup() {
        WireGuardServerBackup backup = new WireGuardServerBackup();
        backup.setMode("FULL");
        backup.setEndpoint(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "vpn.example.test"));
        backup.setPrivateKey(serverPrivateKey());
        backup.setPublicKey(serverPublicKey());
        backup.setUlaPrefix(ULA);
        backup.setPeerIdSequence(2);
        List<WireGuardPeer> peers = new ArrayList<>();
        peers.add(copyPeer(peerA));
        peers.add(copyPeer(peerB));
        backup.setPeers(peers);
        return backup;
    }

    private WireGuardPeer copyPeer(WireGuardPeer source) {
        WireGuardPeer copy = new WireGuardPeer();
        copy.setId(source.getId());
        copy.setName(source.getName());
        copy.setPrivateKey(source.getPrivateKey());
        copy.setPublicKey(source.getPublicKey());
        copy.setPresharedKey(source.getPresharedKey());
        copy.setAllowedIp(source.getAllowedIp());
        copy.setAllowedIp6(source.getAllowedIp6());
        copy.setDeviceId(source.getDeviceId());
        copy.setAllowLanAccess(source.isAllowLanAccess());
        copy.setTunnelMode(WireGuardTunnelMode.FULL_TUNNEL);
        copy.setCustomAllowedIps(new ArrayList<>());
        return copy;
    }

    private Device device(String id, String ip, int systemUserId, boolean wireGuardEnabled) {
        Device device = new Device();
        device.setId(id);
        device.setIpAddresses(List.of(org.eblocker.server.common.data.IpAddress.parse(ip)));
        device.setDefaultSystemUser(systemUserId);
        device.setAssignedUser(systemUserId);
        device.setOperatingUser(systemUserId);
        device.setWireGuardEnabled(wireGuardEnabled);
        return device;
    }

    private UserModule systemUser(int id, String name) {
        return new UserModule(id, 1, name, "SYSTEM", null, null,
                true, null, null, null, null, null);
    }

    private WireGuardPeer peer(int id, String seed, String deviceId, String ipv4, String ipv6) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(id);
        peer.setName("Peer " + seed);
        peer.setDeviceId(deviceId);
        peer.setAllowedIp(ipv4);
        peer.setAllowedIp6(ipv6);
        peer.setPrivateKey(key(seed + "PRIV"));
        peer.setPublicKey(key(seed + "PUB"));
        peer.setPresharedKey(key(seed + "PSK"));
        peer.setAllowLanAccess(false);
        peer.setTunnelMode(WireGuardTunnelMode.FULL_TUNNEL);
        return peer;
    }

    private static String serverPrivateKey() {
        return key("SERVERPRIV");
    }

    private static String serverPublicKey() {
        return key("SERVERPUB");
    }

    private static String key(String prefix) {
        String base = prefix + "A".repeat(43);
        return base.substring(0, 43) + "=";
    }
}
