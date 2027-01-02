package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeStatus;
import org.eblocker.server.common.data.wireguard.WireGuardProviderTelemetry;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.http.backup.WireGuardProviderBackup;
import org.eblocker.server.http.backup.WireGuardServerBackup;
import org.eblocker.server.common.network.WireGuardProviderSystemProbe;
import org.eblocker.server.common.openvpn.RoutingController;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.http.model.WireGuardIpv6Status;
import org.eblocker.server.http.model.WireGuardPreflightReport;
import org.eblocker.server.http.model.WireGuardStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Mutual-exclusion race regression tests for the server experiment
 * (AUS -> LITE) vs provider enable. The server publishes a volatile
 * reservation before preflight and re-checks the provider before wg0 start;
 * the provider re-checks the reservation after preflight and before wg1
 * start. Exactly one side may win under every deterministic interleaving and
 * under repeated concurrent starts.
 */
class WireGuardServerProviderRaceTest {

    private static final String PRIVATE_KEY = "A".repeat(43) + "=";
    private static final String PUBLIC_KEY = "B".repeat(43) + "=";
    private static final String PEER_KEY = "C".repeat(43) + "=";

    @TempDir
    Path tempDir;

    private final class Fixture {
        final DataSource serverDataSource = mock(DataSource.class);
        final AtomicBoolean serverState = new AtomicBoolean(false);
        final WireGuardServerControlService serverControl = mock(WireGuardServerControlService.class);
        final NetworkStateMachine networkStateMachine = mock(NetworkStateMachine.class);
        final DeveloperModeService developerModeService = mock(DeveloperModeService.class);
        final WireGuardPreflightService serverPreflight = mock(WireGuardPreflightService.class);
        final WireGuardPeerService peerService = mock(WireGuardPeerService.class);
        final DataSource providerDataSource = mock(DataSource.class);
        final Map<Class<?>, Object> singletons = new HashMap<>();
        final Map<Integer, WireGuardProviderProfile> profiles = new HashMap<>();
        final WireGuardProviderControlService providerControl = mock(WireGuardProviderControlService.class);
        final RoutingController routingController = mock(RoutingController.class);
        final SquidConfigController squid = mock(SquidConfigController.class);
        final DeviceService deviceService = mock(DeviceService.class);
        final AnonymousService anonymousService = mock(AnonymousService.class);
        final WireGuardProviderSystemProbe systemProbe = mock(WireGuardProviderSystemProbe.class);
        final AtomicReference<WireGuardProviderService> providerRef = new AtomicReference<>();

        final CountDownLatch serverPreflightEntered = new CountDownLatch(1);
        final CountDownLatch serverPreflightRelease = new CountDownLatch(1);
        final AtomicBoolean parkServerPreflight = new AtomicBoolean(false);
        final CountDownLatch providerHelperEntered = new CountDownLatch(1);
        final CountDownLatch providerHelperRelease = new CountDownLatch(1);
        final AtomicBoolean parkProviderHelper = new AtomicBoolean(false);
        final AtomicBoolean providerHelperParkedOnce = new AtomicBoolean(false);
        final CountDownLatch serverBeforeProviderCheck = new CountDownLatch(1);
        final AtomicInteger serverActiveCalls = new AtomicInteger();

        final WireGuardServerService serverService;
        final WireGuardProviderService providerService;

        Fixture() {
            when(serverDataSource.getWireGuardServerState()).thenAnswer(inv -> serverState.get());
            Mockito.doAnswer(inv -> {
                serverState.set(inv.getArgument(0));
                return null;
            }).when(serverDataSource).setWireGuardServerState(anyBoolean());
            when(serverDataSource.getWireGuardIpv6State()).thenReturn(false);
            when(serverDataSource.getWireGuardIpv6Prefix()).thenReturn(null);
            when(serverDataSource.getOpenVpnServerState()).thenReturn(false);
            when(peerService.getPeers()).thenReturn(List.of());
            when(serverControl.getStatus()).thenReturn(new WireGuardStatus("wg0", "inactive", "down", 0, ""));
            when(serverControl.getPublicKey()).thenReturn(PUBLIC_KEY);
            when(serverPreflight.getIpv6Status(any())).thenReturn(new WireGuardIpv6Status());
            when(serverPreflight.evaluate(any(), any())).thenAnswer(inv -> {
                if (parkServerPreflight.get()) {
                    serverPreflightEntered.countDown();
                    try {
                        if (!serverPreflightRelease.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("timed out releasing server preflight");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("interrupted server preflight", e);
                    }
                }
                return passedReport(inv.getArgument(0));
            });
            when(developerModeService.isActive()).thenAnswer(inv -> {
                if ("server-mode-switch".equals(Thread.currentThread().getName())
                        && serverActiveCalls.incrementAndGet() == 2) {
                    serverBeforeProviderCheck.countDown();
                }
                return true;
            });

            serverService = new WireGuardServerService(serverDataSource, peerService, serverControl,
                    networkStateMachine, developerModeService, serverPreflight, new ObjectMapper(),
                    tempDir.toString(), providerRef::get);

            Mockito.when(providerDataSource.save((Object) Mockito.any())).thenAnswer(inv -> {
                Object entity = inv.getArgument(0);
                singletons.put(entity.getClass(), entity);
                return entity;
            });
            Mockito.when(providerDataSource.get(any(Class.class)))
                    .thenAnswer(inv -> singletons.get(inv.getArgument(0)));
            Mockito.when(providerDataSource.save(any(), anyInt())).thenAnswer(inv -> {
                WireGuardProviderProfile profile = inv.getArgument(0);
                profiles.put(inv.getArgument(1), profile);
                return profile;
            });
            Mockito.when(providerDataSource.get(any(Class.class), anyInt()))
                    .thenAnswer(inv -> profiles.get((Integer) inv.getArgument(1)));
            when(providerDataSource.getAll(WireGuardProviderProfile.class))
                    .thenAnswer(inv -> new ArrayList<>(profiles.values()));

            WireGuardProviderProfile profile = new WireGuardProviderProfile();
            profile.setId(1);
            profile.setName("Work");
            profile.setPrivateKey(PRIVATE_KEY);
            profile.setPublicKey(PUBLIC_KEY);
            profile.setAddresses(List.of("10.99.0.2/32"));
            profile.setDnsMode(WireGuardProviderDnsMode.DEFAULT);
            profile.setAcceptDnsLeak(true);
            profile.setRoutingMode(WireGuardProviderRoutingMode.FULL_TUNNEL);
            profile.setKillSwitch(true);
            WireGuardProviderPeer peer = new WireGuardProviderPeer();
            peer.setPublicKey(PEER_KEY);
            peer.setEndpoint("vpn.example.com");
            peer.setPort(51820);
            peer.setPersistentKeepalive(25);
            profile.setPeers(new ArrayList<>(List.of(peer)));
            profiles.put(1, profile);

            WireGuardProviderRuntimeStatus helperStatus = new WireGuardProviderRuntimeStatus();
            helperStatus.setIface("wg1");
            helperStatus.setWg("up");
            helperStatus.setPeers(1);
            helperStatus.setModuleAvailable(true);
            helperStatus.setToolsAvailable(true);
            WireGuardProviderTelemetry telemetry = new WireGuardProviderTelemetry();
            telemetry.setPublicKey(PEER_KEY);
            telemetry.setLatestHandshakeEpochSeconds(1700000000L);
            telemetry.setRxBytes(1L);
            telemetry.setTxBytes(1L);
            helperStatus.setPeerTelemetry(List.of(telemetry));
            when(providerControl.getStatus()).thenAnswer(inv -> {
                if (parkProviderHelper.get() && providerHelperParkedOnce.compareAndSet(false, true)) {
                    providerHelperEntered.countDown();
                    try {
                        if (!providerHelperRelease.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("timed out releasing provider helper");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("interrupted provider helper", e);
                    }
                }
                return helperStatus;
            });
            when(routingController.hasAvailableRoute()).thenReturn(true);
            when(routingController.createWireGuardProviderRoute()).thenReturn(7);
            when(deviceService.getDevices(false)).thenReturn(List.of());
            when(systemProbe.resolveHost(any())).thenReturn(List.of("203.0.113.10"));
            when(systemProbe.isWanRoutable(any())).thenReturn(true);
            when(systemProbe.isKernelModuleAvailable()).thenReturn(true);
            when(systemProbe.areToolsAvailable()).thenReturn(true);
            WireGuardProviderValidator validator = new WireGuardProviderValidator();
            providerService = new WireGuardProviderService(providerDataSource, developerModeService,
                    serverService, providerControl, validator, new WireGuardProviderConfParser(validator),
                    routingController, squid, networkStateMachine, deviceService, anonymousService,
                    systemProbe, 200L, 10L);
            providerRef.set(providerService);
        }

        WireGuardProviderRuntimeState runtimeState() {
            return (WireGuardProviderRuntimeState) singletons.get(WireGuardProviderRuntimeState.class);
        }
    }

    private static WireGuardServerBackup liteServerBackup() {
        WireGuardServerBackup backup = new WireGuardServerBackup();
        backup.setMode("LITE");
        backup.setPrivateKey(PRIVATE_KEY);
        backup.setPublicKey(PUBLIC_KEY);
        backup.setPeerIdSequence(0);
        backup.setPeers(new ArrayList<>());
        return backup;
    }

    private static WireGuardProviderBackup enabledProviderBackup() {
        WireGuardProviderProfile profile = new WireGuardProviderProfile();
        profile.setId(1);
        profile.setName("Work");
        profile.setEnabled(true);
        profile.setPrivateKey(PRIVATE_KEY);
        profile.setPublicKey(PUBLIC_KEY);
        profile.setAddresses(new ArrayList<>(List.of("10.99.0.2/32")));
        profile.setDnsMode(WireGuardProviderDnsMode.DEFAULT);
        profile.setAcceptDnsLeak(true);
        profile.setRoutingMode(WireGuardProviderRoutingMode.FULL_TUNNEL);
        profile.setKillSwitch(true);
        WireGuardProviderPeer peer = new WireGuardProviderPeer();
        peer.setPublicKey(PEER_KEY);
        peer.setEndpoint("vpn.example.com");
        peer.setPort(51820);
        peer.setPersistentKeepalive(25);
        profile.setPeers(new ArrayList<>(List.of(peer)));
        WireGuardProviderBackup backup = new WireGuardProviderBackup();
        backup.setEnabledProfileId(1);
        backup.setProfileIdSequence(1);
        backup.setProfiles(new ArrayList<>(List.of(profile)));
        return backup;
    }

    private static WireGuardPreflightReport passedReport(WireGuardExperimentMode target) {
        WireGuardPreflightReport report = new WireGuardPreflightReport();
        report.setTargetMode(target != null ? target.name() : "LITE");
        report.setCurrentMode(WireGuardExperimentMode.AUS.name());
        report.setPassed(true);
        report.setBlocked(false);
        report.setWarnings(0);
        report.setRequiresConfirmation(false);
        return report;
    }

    private static final class Outcome {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final CountDownLatch done = new CountDownLatch(1);

        void run(Runnable action) {
            try {
                action.run();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        }
    }

    private Thread startThread(String name, Outcome outcome, Runnable action) {
        Thread thread = new Thread(() -> outcome.run(action), name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    @Test
    void serverReservationDuringPreflightWinsAndProviderGets409Repeatedly() throws Exception {
        for (int i = 0; i < 5; i++) {
            Fixture fixture = new Fixture();
            fixture.parkServerPreflight.set(true);
            Outcome serverOutcome = new Outcome();
            Thread serverThread = startThread("server-mode-switch", serverOutcome,
                    () -> fixture.serverService.applyMode(WireGuardExperimentMode.LITE, true));
            assertTrue(fixture.serverPreflightEntered.await(5, TimeUnit.SECONDS),
                    "server did not enter parked preflight (iteration " + i + ")");

            // Server reservation is published before preflight: provider enable
            // must lose immediately with 409 wireguard_server_active.
            WireGuardProviderConflictException conflict = org.junit.jupiter.api.Assertions.assertThrows(
                    WireGuardProviderConflictException.class,
                    () -> fixture.providerService.enableProfile(1));
            assertEquals(409, conflict.getHttpStatus());
            assertEquals("wireguard_server_active", conflict.getResponse().getError());
            assertEquals("server_transition_active", conflict.getResponse().getReason());
            assertFalse(fixture.profiles.get(1).isEnabled());
            assertEquals("DISABLED", fixture.providerService.getStatus().getState());
            assertEquals("transitioning", fixture.providerService.getStatus().getServerMode());
            verify(fixture.providerControl, never()).up(any(), anyInt(), anyInt());

            fixture.serverPreflightRelease.countDown();
            serverThread.join(5000);
            assertFalse(serverThread.isAlive());
            assertNull(serverOutcome.failure.get());
            assertEquals(WireGuardExperimentMode.LITE, fixture.serverService.getMode());
            assertTrue(fixture.serverService.isEnabled());
            assertFalse(fixture.providerService.getStatus().isEnabled());
            assertEquals("LITE", fixture.providerService.getStatus().getServerMode());
        }
    }

    @Test
    void providerEnableInProgressWinsAndServerGets409Repeatedly() throws Exception {
        for (int i = 0; i < 5; i++) {
            Fixture fixture = new Fixture();
            fixture.parkProviderHelper.set(true);
            Outcome providerOutcome = new Outcome();
            AtomicReference<String> providerState = new AtomicReference<>();
            Thread providerThread = startThread("provider-enable", providerOutcome, () -> {
                providerState.set(fixture.providerService.enableProfile(1).getState());
            });
            assertTrue(fixture.providerHelperEntered.await(5, TimeUnit.SECONDS),
                    "provider did not reach parked preflight/helper (iteration " + i + ")");

            Outcome serverOutcome = new Outcome();
            Thread serverThread = startThread("server-mode-switch", serverOutcome,
                    () -> fixture.serverService.applyMode(WireGuardExperimentMode.LITE, true));
            assertTrue(fixture.serverBeforeProviderCheck.await(5, TimeUnit.SECONDS),
                    "server did not reach its provider check (iteration " + i + ")");
            fixture.providerHelperRelease.countDown();
            providerThread.join(5000);
            serverThread.join(5000);
            assertFalse(providerThread.isAlive());
            assertFalse(serverThread.isAlive());
            assertNull(providerOutcome.failure.get());
            assertEquals("CONNECTED", providerState.get());
            assertTrue(fixture.providerService.getStatus().isEnabled());

            assertInstanceOf(WireGuardModeConflictException.class, serverOutcome.failure.get());
            WireGuardModeConflictException conflict = (WireGuardModeConflictException) serverOutcome.failure.get();
            assertEquals("wireguard_provider_active", conflict.getCode());
            assertEquals(WireGuardExperimentMode.AUS, fixture.serverService.getMode());
            assertFalse(fixture.serverService.isEnabled());
            assertNull(fixture.serverService.getStatus().getLastError());
            verify(fixture.serverControl, never()).start(anyBoolean());
        }
    }

    @Test
    void serverBlockedWhileProfileSwitchIsInProgressAndLosesToSwitchedProfile() throws Exception {
        Fixture fixture = new Fixture();
        when(fixture.routingController.createWireGuardProviderRoute()).thenReturn(7, 8);
        WireGuardProviderProfile second = new WireGuardProviderProfile();
        second.setId(2);
        second.setName("Second");
        second.setPrivateKey(PRIVATE_KEY);
        second.setPublicKey(PUBLIC_KEY);
        second.setAddresses(List.of("10.98.0.2/32"));
        second.setDnsMode(WireGuardProviderDnsMode.DEFAULT);
        second.setAcceptDnsLeak(true);
        second.setRoutingMode(WireGuardProviderRoutingMode.FULL_TUNNEL);
        second.setKillSwitch(true);
        WireGuardProviderPeer secondPeer = new WireGuardProviderPeer();
        secondPeer.setPublicKey(PEER_KEY);
        secondPeer.setEndpoint("vpn2.example.com");
        secondPeer.setPort(51820);
        secondPeer.setPersistentKeepalive(25);
        second.setPeers(new ArrayList<>(List.of(secondPeer)));
        fixture.profiles.put(2, second);
        fixture.providerService.enableProfile(1);
        assertEquals("CONNECTED", fixture.providerService.getStatus().getState());

        fixture.parkProviderHelper.set(true);
        fixture.providerHelperParkedOnce.set(false);
        Outcome providerOutcome = new Outcome();
        Thread providerThread = startThread("provider-switch", providerOutcome,
                () -> fixture.providerService.enableProfile(2));
        assertTrue(fixture.providerHelperEntered.await(5, TimeUnit.SECONDS),
                "provider switch did not enter parked helper status");

        Outcome serverOutcome = new Outcome();
        Thread serverThread = startThread("server-mode-switch", serverOutcome,
                () -> fixture.serverService.applyMode(WireGuardExperimentMode.LITE, true));
        assertTrue(fixture.serverBeforeProviderCheck.await(5, TimeUnit.SECONDS),
                "server did not reach its provider check during switch");
        fixture.providerHelperRelease.countDown();
        providerThread.join(5000);
        serverThread.join(5000);
        assertFalse(providerThread.isAlive());
        assertFalse(serverThread.isAlive());
        assertNull(providerOutcome.failure.get());
        WireGuardProviderRuntimeState runtime = fixture.runtimeState();
        assertEquals("CONNECTED", runtime.getState());
        assertEquals(2, runtime.getActiveProfileId());
        assertEquals(8, runtime.getRoute());
        assertTrue(fixture.profiles.get(2).isEnabled());
        assertFalse(fixture.profiles.get(1).isEnabled());

        assertInstanceOf(WireGuardModeConflictException.class, serverOutcome.failure.get());
        WireGuardModeConflictException conflict = (WireGuardModeConflictException) serverOutcome.failure.get();
        assertEquals("wireguard_provider_active", conflict.getCode());
        assertEquals(WireGuardExperimentMode.AUS, fixture.serverService.getMode());
        assertFalse(fixture.serverService.isEnabled());
        assertNull(fixture.serverService.getStatus().getLastError());
        verify(fixture.serverControl, never()).start(anyBoolean());
        verify(fixture.providerControl, never()).down();
    }

    @Test
    void concurrentEnableAndServerSwitchExactlyOneWinsRepeatedly() throws Exception {
        for (int i = 0; i < 10; i++) {
            Fixture fixture = new Fixture();
            CountDownLatch start = new CountDownLatch(1);
            Outcome serverOutcome = new Outcome();
            Outcome providerOutcome = new Outcome();
            Thread serverThread = startThread("server-mode-switch", serverOutcome, () -> {
                await(start);
                fixture.serverService.applyMode(WireGuardExperimentMode.LITE, true);
            });
            Thread providerThread = startThread("provider-enable", providerOutcome, () -> {
                await(start);
                fixture.providerService.enableProfile(1);
            });
            start.countDown();
            serverThread.join(5000);
            providerThread.join(5000);
            assertFalse(serverThread.isAlive(), "server thread hung (iteration " + i + ")");
            assertFalse(providerThread.isAlive(), "provider thread hung (iteration " + i + ")");

            boolean serverWon = serverOutcome.failure.get() == null;
            boolean providerWon = providerOutcome.failure.get() == null;
            assertTrue(serverWon ^ providerWon,
                    "exactly one side must win (iteration " + i + ", serverWon=" + serverWon
                            + ", providerWon=" + providerWon + ")");
            if (serverWon) {
                assertEquals(WireGuardExperimentMode.LITE, fixture.serverService.getMode());
                assertTrue(fixture.serverService.isEnabled());
                assertFalse(fixture.providerService.getStatus().isEnabled());
                assertEquals("DISABLED", fixture.providerService.getStatus().getState());
                assertFalse(fixture.profiles.get(1).isEnabled());
                WireGuardProviderConflictException loser = assertInstanceOf(
                        WireGuardProviderConflictException.class, providerOutcome.failure.get());
                assertEquals("wireguard_server_active", loser.getResponse().getError());
            } else {
                assertEquals("CONNECTED", fixture.providerService.getStatus().getState());
                assertTrue(fixture.providerService.getStatus().isEnabled());
                assertEquals(WireGuardExperimentMode.AUS, fixture.serverService.getMode());
                assertFalse(fixture.serverService.isEnabled());
                WireGuardModeConflictException loser = assertInstanceOf(
                        WireGuardModeConflictException.class, serverOutcome.failure.get());
                assertEquals("wireguard_provider_active", loser.getCode());
                assertNull(fixture.serverService.getStatus().getLastError());
            }
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS), "start latch timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted waiting for start", e);
        }
    }

    @Test
    void providerRestoreWinsAgainstConcurrentServerModeApply() throws Exception {
        Fixture fixture = new Fixture();
        fixture.parkProviderHelper.set(true);
        Outcome providerOutcome = new Outcome();
        Thread providerThread = startThread("provider-restore", providerOutcome,
                () -> fixture.providerService.restoreBackupState(enabledProviderBackup()));
        assertTrue(fixture.providerHelperEntered.await(5, TimeUnit.SECONDS),
                "provider restore did not reach parked helper");

        Outcome serverOutcome = new Outcome();
        Thread serverThread = startThread("server-mode-switch", serverOutcome,
                () -> fixture.serverService.applyMode(WireGuardExperimentMode.LITE, true));
        fixture.providerHelperRelease.countDown();
        providerThread.join(5000);
        serverThread.join(5000);
        assertFalse(providerThread.isAlive());
        assertFalse(serverThread.isAlive());
        assertNull(providerOutcome.failure.get());
        assertEquals("CONNECTED", fixture.providerService.getStatus().getState());
        assertTrue(fixture.providerService.getStatus().isEnabled());

        WireGuardModeConflictException loser = assertInstanceOf(WireGuardModeConflictException.class,
                serverOutcome.failure.get());
        assertEquals("wireguard_provider_active", loser.getCode());
        assertEquals(WireGuardExperimentMode.AUS, fixture.serverService.getMode());
        assertFalse(fixture.serverService.isEnabled());
        verify(fixture.serverControl, never()).start(anyBoolean());
        assertEquals("CONNECTED", fixture.runtimeState().getState());
    }

    @Test
    void serverRestoreWinsAgainstConcurrentProviderRestoreWithoutWg0Wg1Coexistence() throws Exception {
        Fixture fixture = new Fixture();
        CountDownLatch serverStartEntered = new CountDownLatch(1);
        CountDownLatch serverStartRelease = new CountDownLatch(1);
        Mockito.doAnswer(inv -> {
            serverStartEntered.countDown();
            if (!serverStartRelease.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out releasing server start");
            }
            return null;
        }).when(fixture.serverControl).start(false);

        Outcome serverOutcome = new Outcome();
        Thread serverThread = startThread("server-restore", serverOutcome,
                () -> fixture.serverService.restoreBackupState(liteServerBackup()));
        assertTrue(serverStartEntered.await(5, TimeUnit.SECONDS),
                "server restore did not reach parked start");

        Outcome providerOutcome = new Outcome();
        Thread providerThread = startThread("provider-restore", providerOutcome,
                () -> fixture.providerService.restoreBackupState(enabledProviderBackup()));
        providerThread.join(5000);
        assertFalse(providerThread.isAlive());
        assertNull(providerOutcome.failure.get());
        assertEquals("DISABLED", fixture.providerService.getStatus().getState());
        assertFalse(fixture.providerService.getStatus().isEnabled());
        assertFalse(fixture.profiles.get(1).isEnabled());
        verify(fixture.providerControl, never()).up(any(), anyInt(), anyInt());

        serverStartRelease.countDown();
        serverThread.join(5000);
        assertFalse(serverThread.isAlive());
        assertNull(serverOutcome.failure.get());
        assertEquals(WireGuardExperimentMode.LITE, fixture.serverService.getMode());
        assertTrue(fixture.serverService.isEnabled());
        assertTrue(fixture.serverState.get());
        assertFalse(fixture.providerService.getStatus().isEnabled());
    }

    @Test
    void serverRestoreReservationRejectsConcurrentProviderEnableWith409() throws Exception {
        Fixture fixture = new Fixture();
        CountDownLatch serverStartEntered = new CountDownLatch(1);
        CountDownLatch serverStartRelease = new CountDownLatch(1);
        Mockito.doAnswer(inv -> {
            serverStartEntered.countDown();
            if (!serverStartRelease.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out releasing server start");
            }
            return null;
        }).when(fixture.serverControl).start(false);

        Outcome serverOutcome = new Outcome();
        Thread serverThread = startThread("server-restore", serverOutcome,
                () -> fixture.serverService.restoreBackupState(liteServerBackup()));
        assertTrue(serverStartEntered.await(5, TimeUnit.SECONDS),
                "server restore did not reach parked start");

        WireGuardProviderConflictException conflict = org.junit.jupiter.api.Assertions.assertThrows(
                WireGuardProviderConflictException.class,
                () -> fixture.providerService.enableProfile(1));
        assertEquals(409, conflict.getHttpStatus());
        assertEquals("wireguard_server_active", conflict.getResponse().getError());
        assertFalse(fixture.profiles.get(1).isEnabled());
        verify(fixture.providerControl, never()).up(any(), anyInt(), anyInt());

        serverStartRelease.countDown();
        serverThread.join(5000);
        assertFalse(serverThread.isAlive());
        assertNull(serverOutcome.failure.get());
        assertEquals(WireGuardExperimentMode.LITE, fixture.serverService.getMode());
        assertTrue(fixture.serverService.isEnabled());
        assertEquals("DISABLED", fixture.providerService.getStatus().getState());
    }

    @Test
    void serverRestoreBacksOffToAusWhenProviderIsAlreadyActive() {
        Fixture fixture = new Fixture();
        assertEquals("CONNECTED", fixture.providerService.enableProfile(1).getState());

        fixture.serverService.restoreBackupState(liteServerBackup());

        assertEquals(WireGuardExperimentMode.AUS, fixture.serverService.getMode());
        assertFalse(fixture.serverService.isEnabled());
        assertFalse(fixture.serverState.get());
        assertEquals("wireguard_provider_active", fixture.serverService.getStatus().getLastError());
        verify(fixture.serverControl, never()).start(anyBoolean());
        verify(fixture.providerControl, never()).down();
        assertEquals("CONNECTED", fixture.providerService.getStatus().getState());
        assertTrue(fixture.providerService.getStatus().isEnabled());
        assertTrue(fixture.profiles.get(1).isEnabled());
    }

}
