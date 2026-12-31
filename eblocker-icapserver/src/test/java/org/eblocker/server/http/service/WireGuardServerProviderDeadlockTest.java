package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.network.NetworkStateMachine;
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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Regression test for the server↔provider ABBA deadlock: the server lock is
 * held while calling providerService.isAnyProfileEnabledOrActive(), so the
 * provider must never block on the server lock (server mode is a volatile
 * snapshot). The test parks the server thread inside applyMode's lock before
 * the provider check while a provider call enters its own lock and reads the
 * server mode; the old synchronized getMode() deadlocked deterministically.
 */
class WireGuardServerProviderDeadlockTest {

    @TempDir
    Path tempDir;

    @Test
    void providerPreflightAndServerModeSwitchDoNotDeadlock() throws Exception {
        DataSource serverDataSource = mock(DataSource.class);
        AtomicBoolean serverState = new AtomicBoolean(false);
        when(serverDataSource.getWireGuardServerState()).thenAnswer(inv -> serverState.get());
        doAnswer(inv -> {
            serverState.set(inv.getArgument(0));
            return null;
        }).when(serverDataSource).setWireGuardServerState(anyBoolean());
        when(serverDataSource.getWireGuardIpv6State()).thenReturn(false);
        when(serverDataSource.getWireGuardIpv6Prefix()).thenReturn(null);

        WireGuardPeerService peerService = mock(WireGuardPeerService.class);
        when(peerService.getPeers()).thenReturn(List.of());
        WireGuardServerControlService serverControl = mock(WireGuardServerControlService.class);
        when(serverControl.getStatus()).thenReturn(new WireGuardStatus("wg0", "inactive", "down", 0, ""));
        when(serverControl.getPublicKey()).thenReturn("A".repeat(43) + "=");
        NetworkStateMachine networkStateMachine = mock(NetworkStateMachine.class);
        DeveloperModeService developerModeService = mock(DeveloperModeService.class);
        WireGuardPreflightService serverPreflight = mock(WireGuardPreflightService.class);
        when(serverPreflight.getIpv6Status(any())).thenReturn(new WireGuardIpv6Status());
        when(serverPreflight.evaluate(any(), any())).thenAnswer(inv -> {
            WireGuardPreflightReport report = new WireGuardPreflightReport();
            report.setTargetMode(WireGuardExperimentMode.LITE.name());
            report.setCurrentMode(WireGuardExperimentMode.AUS.name());
            report.setPassed(true);
            report.setBlocked(false);
            report.setWarnings(0);
            report.setRequiresConfirmation(false);
            return report;
        });

        CountDownLatch serverInsideLock = new CountDownLatch(1);
        CountDownLatch releaseServer = new CountDownLatch(1);
        AtomicInteger serverActiveCalls = new AtomicInteger();
        when(developerModeService.isActive()).thenAnswer(inv -> {
            if ("server-mode-switch".equals(Thread.currentThread().getName())) {
                if (serverActiveCalls.incrementAndGet() == 2) {
                    serverInsideLock.countDown();
                    if (!releaseServer.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to release server thread");
                    }
                }
            }
            return true;
        });

        AtomicReference<WireGuardProviderService> providerRef = new AtomicReference<>();
        WireGuardServerService serverService = new WireGuardServerService(serverDataSource, peerService,
                serverControl, networkStateMachine, developerModeService, serverPreflight,
                new ObjectMapper(), tempDir.toString(), providerRef::get);

        DataSource providerDataSource = mock(DataSource.class);
        when(providerDataSource.getAll(WireGuardProviderProfile.class)).thenReturn(List.of());
        when(providerDataSource.get(any(Class.class))).thenReturn(null);
        CountDownLatch providerInsideLock = new CountDownLatch(1);
        WireGuardProviderControlService providerControl = mock(WireGuardProviderControlService.class);
        when(providerControl.getStatus()).thenAnswer(inv -> {
            // Called while getPreflight holds the provider lock (after reading
            // the lock-free server mode): signals that the provider side is
            // inside its critical section without any timing sleep.
            providerInsideLock.countDown();
            return new org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeStatus();
        });
        RoutingController routingController = mock(RoutingController.class);
        when(routingController.hasAvailableRoute()).thenReturn(true);
        SquidConfigController squidConfigController = mock(SquidConfigController.class);
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDevices(false)).thenReturn(List.of());
        AnonymousService anonymousService = mock(AnonymousService.class);
        WireGuardProviderSystemProbe systemProbe = mock(WireGuardProviderSystemProbe.class);
        WireGuardProviderValidator validator = new WireGuardProviderValidator();
        WireGuardProviderService providerService = new WireGuardProviderService(providerDataSource,
                developerModeService, serverService, providerControl, validator,
                new WireGuardProviderConfParser(validator), routingController, squidConfigController,
                networkStateMachine, deviceService, anonymousService, systemProbe, 100L, 10L);
        providerRef.set(providerService);

        AtomicReference<Throwable> serverFailure = new AtomicReference<>();
        Thread serverThread = new Thread(() -> {
            try {
                serverService.applyMode(WireGuardExperimentMode.LITE, true);
            } catch (Throwable t) {
                serverFailure.set(t);
            }
        }, "server-mode-switch");
        serverThread.setDaemon(true);
        serverThread.start();
        assertTrue(serverInsideLock.await(5, TimeUnit.SECONDS), "server thread did not enter applyMode lock");

        AtomicReference<Throwable> providerFailure = new AtomicReference<>();
        Thread providerThread = new Thread(() -> {
            try {
                providerService.getPreflight(null);
            } catch (Throwable t) {
                providerFailure.set(t);
            }
        }, "provider-preflight");
        providerThread.setDaemon(true);
        providerThread.start();
        try {
            assertTrue(providerInsideLock.await(5, TimeUnit.SECONDS),
                    "provider thread did not acquire its lock and reach the server-mode read marker");
        } finally {
            releaseServer.countDown();
        }
        serverThread.join(5000);
        providerThread.join(5000);

        assertFalse(providerThread.isAlive(), "provider preflight deadlocked with server mode switch");
        assertFalse(serverThread.isAlive(), "server mode switch deadlocked with provider lock");
        assertNull(serverFailure.get());
        assertNull(providerFailure.get());
    }
}
