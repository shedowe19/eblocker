package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.NetworkStateId;
import org.eblocker.server.common.data.events.EventLogger;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.network.Ip6PrefixMonitor;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.DnsEnableByDefaultChecker;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.network.unix.IpSets;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.http.model.WireGuardIpv6Status;
import org.eblocker.server.http.model.WireGuardPeerTelemetry;
import org.eblocker.server.http.model.WireGuardPreflightCheck;
import org.eblocker.server.http.model.WireGuardPreflightReport;
import org.eblocker.server.http.model.WireGuardServerStatusView;
import org.eblocker.server.http.model.WireGuardStatus;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.ServiceException;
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

class WireGuardServerServiceTest {

    private static final String PUBLIC_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String ULA = "fd12:3456:789a:1::/64";
    private static final List<String> DNS_SERVERS = List.of("fd12:3456:789a:1::1", "10.13.13.1");

    @TempDir
    Path tempDir;

    private DataSource dataSource;
    private WireGuardPeerService peerService;
    private WireGuardServerControlService controlService;
    private NetworkStateMachine networkStateMachine;
    private DeveloperModeService developerModeService;
    private WireGuardPreflightService preflightService;
    private AtomicReference<String> prefixRef;
    private AtomicBoolean ipv6State;
    private WireGuardServerService service;

    @BeforeEach
    void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        peerService = Mockito.mock(WireGuardPeerService.class);
        controlService = Mockito.mock(WireGuardServerControlService.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        developerModeService = Mockito.mock(DeveloperModeService.class);
        preflightService = Mockito.mock(WireGuardPreflightService.class);
        Mockito.when(developerModeService.isActive()).thenReturn(true);
        AtomicBoolean serverState = new AtomicBoolean(false);
        prefixRef = new AtomicReference<>();
        ipv6State = new AtomicBoolean(false);
        Mockito.when(dataSource.getWireGuardServerState()).thenAnswer(invocation -> serverState.get());
        Mockito.doAnswer(invocation -> {
            serverState.set(invocation.getArgument(0));
            return null;
        }).when(dataSource).setWireGuardServerState(Mockito.anyBoolean());
        Mockito.when(dataSource.getWireGuardIpv6State()).thenAnswer(invocation -> ipv6State.get());
        Mockito.doAnswer(invocation -> {
            ipv6State.set(invocation.getArgument(0));
            return null;
        }).when(dataSource).setWireGuardIpv6State(Mockito.anyBoolean());
        Mockito.when(dataSource.getWireGuardIpv6Prefix()).thenAnswer(invocation -> prefixRef.get());
        Mockito.doAnswer(invocation -> {
            prefixRef.set(invocation.getArgument(0));
            return null;
        }).when(dataSource).setWireGuardIpv6Prefix(Mockito.anyString());
        Mockito.doAnswer(invocation -> {
            prefixRef.set(null);
            return null;
        }).when(dataSource).deleteWireGuardIpv6Prefix();
        Mockito.when(controlService.ensureUla()).thenReturn(ULA);
        Mockito.when(preflightService.isFullIpv6Ready()).thenReturn(true);
        Mockito.when(preflightService.isWireGuardUlaAcceptable(Mockito.anyString())).thenReturn(true);
        Mockito.when(preflightService.evaluate(Mockito.any(), Mockito.any()))
                .thenAnswer(invocation -> report(invocation.getArgument(0),
                        invocation.getArgument(1), List.of()));
        Mockito.when(preflightService.getIpv6Status(Mockito.any())).thenAnswer(invocation -> {
            WireGuardExperimentMode mode = invocation.getArgument(0);
            WireGuardIpv6Status status = new WireGuardIpv6Status();
            if (mode == WireGuardExperimentMode.FULL) {
                status.setAvailable(true);
                status.setRoutingApi(true);
                status.setPrefix(prefixRef.get());
                status.setDnsPushed(prefixRef.get() != null);
            }
            return status;
        });
        Mockito.when(controlService.getStatus()).thenReturn(runtimeStatus());
        Mockito.when(controlService.getPublicKey()).thenReturn(PUBLIC_KEY);
        Mockito.when(peerService.getPeers()).thenReturn(List.of());
        service = new WireGuardServerService(dataSource, peerService, controlService,
                networkStateMachine, developerModeService, preflightService,
                new ObjectMapper(), tempDir.toString());
    }

    @Test
    void initWithInactiveDeveloperWipesStateAndStopsStaleRuntime() throws Exception {
        Mockito.when(developerModeService.isActive()).thenReturn(false);
        writeModeFile("FULL");
        prefixRef.set(ULA);
        ipv6State.set(true);

        service.init();

        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        Mockito.verify(controlService).stop();
        Mockito.verify(controlService).clearPrivateKey();
        Mockito.verify(peerService).deleteAllPeers();
        Mockito.verify(dataSource).delete(WireGuardEndpointConfig.class);
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(dataSource).deleteWireGuardIpv6Prefix();
        Mockito.verifyNoInteractions(networkStateMachine);
        assertFalse(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
        assertEquals(null, prefixRef.get());
        assertFalse(ipv6State.get());
    }

    @Test
    void initWithActiveAusStopsStaleRuntimeWithoutWipingData() throws Exception {
        writeModeFile("AUS");
        service.init();

        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        Mockito.verify(controlService).stop();
        Mockito.verify(controlService, Mockito.never()).clearPrivateKey();
        Mockito.verify(peerService, Mockito.never()).deleteAllPeers();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(dataSource, Mockito.never()).deleteWireGuardIpv6Prefix();
        Mockito.verifyNoInteractions(networkStateMachine);
    }

    @Test
    void initWithActiveLiteRestoresRuntimeAndRefreshesFirewall() throws Exception {
        writeModeFile("LITE");
        service.init();

        InOrder order = Mockito.inOrder(peerService, controlService, dataSource, networkStateMachine);
        order.verify(peerService).reconcilePeers(false, null);
        order.verify(controlService).start(false);
        order.verify(dataSource).setWireGuardServerState(true);
        order.verify(dataSource).setWireGuardIpv6State(false);
        order.verify(networkStateMachine).updateFirewall();
        assertEquals(WireGuardExperimentMode.LITE, service.getMode());
        WireGuardServerStatusView status = service.getStatus();
        assertTrue(status.isEnabled());
        assertEquals("LITE", status.getMode());
        assertEquals(null, status.getLastError());
        Mockito.verify(controlService, Mockito.never()).ensureUla();
        Mockito.verify(peerService, Mockito.never()).assignIpv6Addresses(Mockito.anyString());
    }

    @Test
    void initWithActiveFullRestoresDualStackRuntimeWithUlaAndIpv6State() throws Exception {
        writeModeFile("FULL");
        service.init();

        InOrder order = Mockito.inOrder(controlService, peerService, dataSource, networkStateMachine);
        order.verify(controlService).ensureUla();
        order.verify(peerService).assignIpv6Addresses(ULA);
        order.verify(peerService).reconcilePeers(true, ULA);
        order.verify(controlService).start(true);
        order.verify(dataSource).setWireGuardServerState(true);
        order.verify(dataSource).setWireGuardIpv6State(true);
        order.verify(networkStateMachine).updateFirewall();
        assertEquals(WireGuardExperimentMode.FULL, service.getMode());
        assertTrue(service.isRoutingApiAvailable());
        assertTrue(ipv6State.get());
        assertEquals(ULA, prefixRef.get());
        WireGuardServerStatusView status = service.getStatus();
        assertTrue(status.isEnabled());
        assertEquals("FULL", status.getMode());
        assertEquals(null, status.getLastError());
        assertTrue(status.getCapabilities().isRoutingApi());
        assertTrue(status.getCapabilities().isIpv6Tunnel());
        assertTrue(status.getCapabilities().isDnsPush());
        assertEquals(2, status.getCapabilities().getPhase());
        assertEquals(1280, status.getMtu());
        assertTrue(status.isDnsPushed());
        assertEquals(DNS_SERVERS, status.getDnsServers());
        assertEquals(ULA, status.getIpv6().getPrefix());
        assertTrue(status.getIpv6().isDnsPushed());
        assertTrue(status.getIpv6().isRoutingApi());
    }

    @Test
    void initFullFailureFailsClosedWithSafeErrorAndClearsIpv6RuntimeState() throws Exception {
        writeModeFile("FULL");
        Mockito.doThrow(new IllegalStateException("start failed")).when(controlService).start(true);

        service.init();

        Mockito.verify(controlService).stop();
        Mockito.verify(controlService).clearPrivateKey();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(dataSource).deleteWireGuardIpv6Prefix();
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
        Mockito.verify(peerService).refreshPeerDnsMapping();
        WireGuardServerStatusView status = service.getStatus();
        assertFalse(status.isEnabled());
        assertEquals("FULL", status.getMode());
        assertEquals("boot_start_failed", status.getLastError());
        assertFalse(ipv6State.get());
        assertEquals(null, prefixRef.get());
    }

    @Test
    void initFullFailsClosedWithoutWipingKeysWhenIpv6PrerequisitesDisappeared() throws Exception {
        writeModeFile("FULL");
        Mockito.when(preflightService.isFullIpv6Ready()).thenReturn(false);
        prefixRef.set(ULA);

        service.init();

        WireGuardServerStatusView status = service.getStatus();
        assertFalse(status.isEnabled());
        assertEquals("FULL", status.getMode());
        assertEquals("ipv6_prerequisites_missing", status.getLastError());
        Mockito.verify(controlService).stop();
        Mockito.verify(controlService, Mockito.never()).clearPrivateKey();
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).ensureUla();
        Mockito.verify(peerService, Mockito.never()).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(peerService).refreshPeerDnsMapping();
        // Persisted Full mode and ULA mirror stay so a later successful start can re-apply.
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"FULL\""));
        assertEquals(ULA, prefixRef.get());
    }

    @Test
    void initLiteFailureFailsClosedAndRecordsSafeError() throws Exception {
        writeModeFile("LITE");
        Mockito.doThrow(new IllegalStateException("start failed")).when(controlService).start(false);

        service.init();

        Mockito.verify(controlService).stop();
        Mockito.verify(controlService).clearPrivateKey();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
        Mockito.verify(peerService).refreshPeerDnsMapping();
        WireGuardServerStatusView status = service.getStatus();
        assertFalse(status.isEnabled());
        assertEquals("LITE", status.getMode());
        assertEquals("boot_start_failed", status.getLastError());
    }

    @Test
    void corruptModeFileIsTreatedAsAus() throws Exception {
        Files.writeString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME), "{not-json",
                StandardCharsets.UTF_8);
        service.init();

        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        Mockito.verify(controlService).stop();
        Mockito.verify(peerService, Mockito.never()).deleteAllPeers();
    }

    @Test
    void applyLiteRunsPreflightStartsAndPersistsMode() throws Exception {
        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.LITE, false);

        InOrder order = Mockito.inOrder(controlService, peerService, dataSource, networkStateMachine);
        order.verify(peerService).reconcilePeers(false, null);
        order.verify(controlService).init(false);
        order.verify(controlService).start(false);
        order.verify(dataSource).setWireGuardServerState(true);
        order.verify(dataSource).setWireGuardIpv6State(false);
        order.verify(networkStateMachine).updateFirewall();
        assertEquals(WireGuardExperimentMode.LITE, service.getMode());
        assertTrue(status.isEnabled());
        assertEquals("LITE", status.getMode());
        assertEquals(1420, status.getMtu());
        assertFalse(status.isDnsPushed());
        assertTrue(status.getDnsServers().isEmpty());
        assertFalse(status.getCapabilities().isIpv6Tunnel());
        assertFalse(status.getCapabilities().isDnsPush());
        String modeJson = Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME),
                StandardCharsets.UTF_8);
        assertTrue(modeJson.contains("\"LITE\""));
        assertEquals(java.util.Set.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
    }

    @Test
    void warningsRequireConfirmationAndConfirmApplies() {
        WireGuardPreflightCheck warn = new WireGuardPreflightCheck("ipv6_lite_leak",
                WireGuardPreflightCheck.WARN, "key", "feature=true,global=true");
        Mockito.when(preflightService.evaluate(Mockito.eq(WireGuardExperimentMode.LITE), Mockito.any()))
                .thenAnswer(invocation -> report(invocation.getArgument(0),
                        invocation.getArgument(1), List.of(warn)));

        WireGuardModeConflictException conflict = assertThrows(WireGuardModeConflictException.class,
                () -> service.applyMode(WireGuardExperimentMode.LITE, false));
        assertEquals("warnings_require_confirmation", conflict.getCode());
        assertNotNull(conflict.getReport());
        assertTrue(conflict.getReport().isRequiresConfirmation());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());

        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.LITE, true);
        assertEquals("LITE", status.getMode());
        Mockito.verify(controlService).start(false);
    }

    @Test
    void openVpnServerActiveBlocksLiteWithConflictAndCheckResults() {
        WireGuardPreflightCheck fail = new WireGuardPreflightCheck("openvpn_server",
                WireGuardPreflightCheck.FAIL, "key", "active");
        Mockito.when(preflightService.evaluate(Mockito.eq(WireGuardExperimentMode.LITE), Mockito.any()))
                .thenAnswer(invocation -> report(invocation.getArgument(0),
                        invocation.getArgument(1), List.of(fail)));

        WireGuardModeConflictException conflict = assertThrows(WireGuardModeConflictException.class,
                () -> service.applyMode(WireGuardExperimentMode.LITE, true));
        assertEquals("openvpn_server_active", conflict.getCode());
        assertTrue(conflict.getReport().isBlocked());
        assertTrue(conflict.getReport().getChecks().contains(fail));
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(dataSource, Mockito.never()).setWireGuardServerState(true);
    }

    @Test
    void applyFullRequiresWarningConfirmationThenStartsDualStackRuntime() throws Exception {
        WireGuardPreflightCheck warn = new WireGuardPreflightCheck("endpoint",
                WireGuardPreflightCheck.WARN, "key", "not configured");
        Mockito.when(preflightService.evaluate(Mockito.eq(WireGuardExperimentMode.FULL), Mockito.any()))
                .thenAnswer(invocation -> report(invocation.getArgument(0),
                        invocation.getArgument(1), List.of(warn)));

        WireGuardModeConflictException conflict = assertThrows(WireGuardModeConflictException.class,
                () -> service.applyMode(WireGuardExperimentMode.FULL, false));
        assertEquals("warnings_require_confirmation", conflict.getCode());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).ensureUla();
        assertFalse(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));

        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.FULL, true);

        InOrder order = Mockito.inOrder(controlService, peerService, dataSource, networkStateMachine);
        order.verify(controlService).ensureUla();
        order.verify(dataSource).setWireGuardIpv6Prefix(ULA);
        order.verify(peerService).assignIpv6Addresses(ULA);
        order.verify(peerService).reconcilePeers(true, ULA);
        order.verify(controlService).init(true);
        order.verify(controlService).start(true);
        order.verify(dataSource).setWireGuardServerState(true);
        order.verify(dataSource).setWireGuardIpv6State(true);
        order.verify(networkStateMachine).updateFirewall();
        assertEquals(WireGuardExperimentMode.FULL, service.getMode());
        assertTrue(service.isRoutingApiAvailable());
        assertEquals("FULL", status.getMode());
        assertTrue(status.isEnabled());
        assertTrue(status.getCapabilities().isRoutingApi());
        assertTrue(status.getCapabilities().isIpv6Tunnel());
        assertTrue(status.getCapabilities().isDnsPush());
        assertEquals(1280, status.getMtu());
        assertTrue(status.isDnsPushed());
        assertEquals(DNS_SERVERS, status.getDnsServers());
        assertTrue(ipv6State.get());
        String modeJson = Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME),
                StandardCharsets.UTF_8);
        assertTrue(modeJson.contains("\"FULL\""));
    }

    @Test
    void applyFullBlockedByIpv6PreflightFailureReportsCheckResults() {
        WireGuardPreflightCheck fail = new WireGuardPreflightCheck("ipv6_global_address",
                WireGuardPreflightCheck.FAIL, "key", "absent");
        Mockito.when(preflightService.evaluate(Mockito.eq(WireGuardExperimentMode.FULL), Mockito.any()))
                .thenAnswer(invocation -> report(invocation.getArgument(0),
                        invocation.getArgument(1), List.of(fail)));
        WireGuardModeConflictException blocked = assertThrows(WireGuardModeConflictException.class,
                () -> service.applyMode(WireGuardExperimentMode.FULL, true));
        assertEquals("preflight_failed", blocked.getCode());
        assertTrue(blocked.getReport().isBlocked());
        assertTrue(blocked.getReport().getChecks().contains(fail));
        Mockito.verify(controlService, Mockito.never()).ensureUla();
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(peerService, Mockito.never()).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
    }

    @Test
    void applyFullBlockedByCorruptUlaPreflightReturns409WithoutHelperOrStateMutation() {
        WireGuardPreflightCheck fail = new WireGuardPreflightCheck("ipv6_ula",
                WireGuardPreflightCheck.FAIL, "adminconsole.developer.wireguard.check.ipv6_ula", "invalid");
        Mockito.when(preflightService.evaluate(Mockito.eq(WireGuardExperimentMode.FULL), Mockito.any()))
                .thenAnswer(invocation -> report(invocation.getArgument(0),
                        invocation.getArgument(1), List.of(fail)));

        WireGuardModeConflictException conflict = assertThrows(WireGuardModeConflictException.class,
                () -> service.applyMode(WireGuardExperimentMode.FULL, true));
        assertEquals("preflight_failed", conflict.getCode());
        assertTrue(conflict.getReport().isBlocked());
        assertEquals(fail, conflict.getReport().getChecks().get(0));
        Mockito.verify(controlService, Mockito.never()).ensureUla();
        Mockito.verify(controlService, Mockito.never()).init(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(dataSource, Mockito.never()).setWireGuardIpv6Prefix(Mockito.anyString());
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(service.isEnabled());
    }

    @Test
    void applyFullBlockedByPreflightFailureOrOpenVpnConflict() {
        WireGuardPreflightCheck fail = new WireGuardPreflightCheck("wireguard_module",
                WireGuardPreflightCheck.FAIL, "key", "missing");
        Mockito.when(preflightService.evaluate(Mockito.eq(WireGuardExperimentMode.FULL), Mockito.any()))
                .thenAnswer(invocation -> report(invocation.getArgument(0),
                        invocation.getArgument(1), List.of(fail)));
        WireGuardModeConflictException blocked = assertThrows(WireGuardModeConflictException.class,
                () -> service.applyMode(WireGuardExperimentMode.FULL, true));
        assertEquals("preflight_failed", blocked.getCode());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());

        Mockito.reset(preflightService);
        Mockito.when(preflightService.isFullIpv6Ready()).thenReturn(true);
        Mockito.when(preflightService.getIpv6Status(Mockito.any())).thenReturn(new WireGuardIpv6Status());
        Mockito.when(preflightService.evaluate(Mockito.any(), Mockito.any()))
                .thenAnswer(invocation -> report(invocation.getArgument(0),
                        invocation.getArgument(1), List.of()));
        Mockito.when(dataSource.getOpenVpnServerState()).thenReturn(true);
        WireGuardModeConflictException openVpn = assertThrows(WireGuardModeConflictException.class,
                () -> service.applyMode(WireGuardExperimentMode.FULL, true));
        assertEquals("openvpn_server_active", openVpn.getCode());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
    }

    @Test
    void switchRunningLiteToFullEnsuresUlaSyncsDualPeersAndRefreshesFirewall() throws Exception {
        service.applyMode(WireGuardExperimentMode.LITE, true);
        Mockito.clearInvocations(controlService, peerService, dataSource, networkStateMachine, preflightService);

        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.FULL, true);

        assertEquals("FULL", status.getMode());
        assertTrue(service.isRoutingApiAvailable());
        Mockito.verify(controlService).ensureUla();
        Mockito.verify(controlService).init(true);
        Mockito.verify(peerService).assignIpv6Addresses(ULA);
        Mockito.verify(peerService).reconcilePeers(true, ULA);
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).stop();
        Mockito.verify(dataSource, Mockito.never()).setWireGuardServerState(Mockito.anyBoolean());
        Mockito.verify(dataSource).setWireGuardIpv6State(true);
        Mockito.verify(networkStateMachine).updateFirewall();
        assertTrue(ipv6State.get());
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"FULL\""));
    }

    @Test
    void switchRunningLiteToFullReconcilesPeersBeforeWritingInterfaceConfig() throws Exception {
        service.applyMode(WireGuardExperimentMode.LITE, true);
        Mockito.clearInvocations(controlService, peerService, dataSource, networkStateMachine, preflightService);

        service.applyMode(WireGuardExperimentMode.FULL, true);

        InOrder order = Mockito.inOrder(controlService, peerService, dataSource, networkStateMachine);
        order.verify(controlService).ensureUla();
        order.verify(peerService).assignIpv6Addresses(ULA);
        order.verify(peerService).reconcilePeers(true, ULA);
        order.verify(controlService).init(true);
        order.verify(dataSource).setWireGuardIpv6State(true);
        order.verify(networkStateMachine).updateFirewall();
        order.verify(peerService).refreshPeerDnsMapping();
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).stop();
    }

    @Test
    void revocationDuringEnableReconcilesAfterStateTrueBeforeFirewallAndDns() throws Exception {
        java.util.concurrent.atomic.AtomicInteger reconciles = new java.util.concurrent.atomic.AtomicInteger();
        Mockito.doAnswer(inv -> {
            reconciles.incrementAndGet();
            return null;
        }).when(peerService).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        Mockito.when(peerService.getLastAppliedAuthorizationSignature())
                .thenAnswer(inv -> reconciles.get() <= 1 ? "allowed" : "denied");
        Mockito.when(peerService.currentAuthorizationSignature()).thenReturn("denied");

        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.LITE, true);

        assertEquals("LITE", status.getMode());
        assertTrue(status.isEnabled());
        InOrder order = Mockito.inOrder(controlService, peerService, dataSource, networkStateMachine);
        order.verify(peerService).reconcilePeers(false, null);
        order.verify(controlService).init(false);
        order.verify(controlService).start(false);
        order.verify(dataSource).setWireGuardServerState(true);
        order.verify(dataSource).setWireGuardIpv6State(false);
        order.verify(peerService).reconcilePeers(false, null);
        order.verify(networkStateMachine).updateFirewall();
        order.verify(peerService).refreshPeerDnsMapping();
        Mockito.verify(peerService, Mockito.times(2)).reconcilePeers(false, null);
    }

    @Test
    void devicePolicyChangeDuringFirewallSettleIsReconciledBeforeFinalFirewallAndDns() throws Exception {
        java.util.concurrent.atomic.AtomicInteger reconciles = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger firewalls = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger dnsRefreshes = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean denied = new java.util.concurrent.atomic.AtomicBoolean(false);
        Mockito.doAnswer(inv -> {
            reconciles.incrementAndGet();
            return null;
        }).when(peerService).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        Mockito.when(peerService.getLastAppliedAuthorizationSignature())
                .thenAnswer(inv -> reconciles.get() <= 1 ? "allowed" : "denied");
        Mockito.when(peerService.currentAuthorizationSignature())
                .thenAnswer(inv -> denied.get() ? "denied" : "allowed");
        Mockito.doAnswer(inv -> {
            if (firewalls.incrementAndGet() == 1) {
                denied.set(true);
            }
            return null;
        }).when(networkStateMachine).updateFirewall();
        Mockito.doAnswer(inv -> {
            dnsRefreshes.incrementAndGet();
            return null;
        }).when(peerService).refreshPeerDnsMapping();

        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.LITE, true);

        assertEquals("LITE", status.getMode());
        assertEquals(2, reconciles.get());
        assertEquals(2, firewalls.get());
        assertEquals(2, dnsRefreshes.get());
        InOrder order = Mockito.inOrder(peerService, networkStateMachine);
        order.verify(peerService).reconcilePeers(false, null);
        order.verify(networkStateMachine).updateFirewall();
        order.verify(peerService).reconcilePeers(false, null);
        order.verify(networkStateMachine).updateFirewall();
        order.verify(peerService).refreshPeerDnsMapping();
    }

    @Test
    void authorizationFailClosedStopMakesServerStateConsistentAndAllowsReenable() throws Exception {
        service.applyMode(WireGuardExperimentMode.LITE, true);
        Mockito.clearInvocations(controlService, peerService, networkStateMachine, dataSource);

        service.failClosedAfterAuthorizationReconcileFailure("authorization_reconcile_failed");

        WireGuardServerStatusView status = service.getStatus();
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(status.isEnabled());
        assertFalse(status.getCapabilities().isRoutingApi());
        assertFalse(ipv6State.get());
        assertEquals("authorization_reconcile_failed", status.getLastError());
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"AUS\""));
        Mockito.verify(controlService).stop();
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(peerService).refreshPeerDnsMapping();
        assertFalse(service.isProviderActivationBlocked());

        Mockito.clearInvocations(controlService, peerService, networkStateMachine, dataSource);
        WireGuardServerStatusView restarted = service.applyMode(WireGuardExperimentMode.LITE, true);

        assertEquals("LITE", restarted.getMode());
        assertTrue(restarted.isEnabled());
        assertNull(restarted.getLastError());
        Mockito.verify(peerService).reconcilePeers(false, null);
        Mockito.verify(controlService).init(false);
        Mockito.verify(controlService).start(false);
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"LITE\""));
    }

    @Test
    void downgradeFullToLiteSkipsPreflightSyncsIpv4PeersAndRemovesIpv6FirewallState() throws Exception {
        service.applyMode(WireGuardExperimentMode.FULL, true);
        Mockito.clearInvocations(controlService, peerService, dataSource, networkStateMachine,
                preflightService);

        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.LITE, false);

        assertEquals("LITE", status.getMode());
        assertFalse(service.isRoutingApiAvailable());
        assertFalse(status.getCapabilities().isRoutingApi());
        assertFalse(status.getCapabilities().isIpv6Tunnel());
        assertFalse(status.getCapabilities().isDnsPush());
        assertEquals(1420, status.getMtu());
        Mockito.verify(preflightService, Mockito.never()).evaluate(Mockito.any(), Mockito.any());
        Mockito.verify(controlService).init(false);
        Mockito.verify(peerService).reconcilePeers(false, null);
        Mockito.verify(peerService, Mockito.never()).assignIpv6Addresses(Mockito.anyString());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).stop();
        Mockito.verify(dataSource, Mockito.never()).setWireGuardServerState(Mockito.anyBoolean());
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(networkStateMachine).updateFirewall();
        assertFalse(ipv6State.get());
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"LITE\""));
    }

    @Test
    void failedSwitchFullToLiteRestoresFullModeRuntimeAndFile() throws Exception {
        service.applyMode(WireGuardExperimentMode.FULL, true);
        Mockito.clearInvocations(controlService, peerService, dataSource, networkStateMachine);
        Mockito.doThrow(new IllegalStateException("firewall failed"))
                .doNothing().when(networkStateMachine).updateFirewall();

        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.LITE, false));
        assertEquals("adminconsole.developer.error.wireguardModeSwitchFailed", exception.getMessage());
        assertEquals(500, exception.getHttpStatus().code());
        assertEquals(WireGuardExperimentMode.FULL, service.getMode());
        assertTrue(service.isRoutingApiAvailable());
        assertTrue(ipv6State.get());
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"FULL\""));
        Mockito.verify(controlService).stop();
        Mockito.verify(controlService).init(true);
        Mockito.verify(peerService).reconcilePeers(true, ULA);
        Mockito.verify(controlService).start(true);
        Mockito.verify(dataSource).setWireGuardServerState(true);
        Mockito.verify(networkStateMachine, Mockito.times(2)).updateFirewall();
    }

    @Test
    void applyFullRejectsUnacceptableUlaFromHelperBeforeAnyStateMutation() throws Exception {
        Mockito.when(preflightService.isWireGuardUlaAcceptable(ULA)).thenReturn(false);

        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.FULL, true));
        assertEquals("adminconsole.developer.error.wireguardEnableFailed", exception.getMessage());
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(service.isEnabled());
        assertFalse(ipv6State.get());
        assertEquals(null, prefixRef.get());
        Mockito.verify(controlService, Mockito.never()).init(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(peerService, Mockito.never()).assignIpv6Addresses(Mockito.anyString());
        Mockito.verify(peerService, Mockito.never()).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        Mockito.verify(dataSource, Mockito.never()).setWireGuardIpv6Prefix(Mockito.anyString());
        Mockito.verify(dataSource, Mockito.never()).setWireGuardIpv6State(true);
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"AUS\""));
    }

    @Test
    void switchLiteToFullRejectsUnacceptableUlaWithoutPartialState() throws Exception {
        service.applyMode(WireGuardExperimentMode.LITE, true);
        Mockito.clearInvocations(controlService, peerService, dataSource, networkStateMachine);
        Mockito.when(preflightService.isWireGuardUlaAcceptable(ULA)).thenReturn(false);

        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.FULL, true));
        assertEquals("adminconsole.developer.error.wireguardModeSwitchFailed", exception.getMessage());
        assertEquals(WireGuardExperimentMode.LITE, service.getMode());
        assertFalse(ipv6State.get());
        Mockito.verify(controlService, Mockito.never()).init(true);
        Mockito.verify(peerService, Mockito.never()).reconcilePeers(true, ULA);
        Mockito.verify(dataSource, Mockito.never()).setWireGuardIpv6State(true);
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"LITE\""));
    }

    @Test
    void applyFullStartFailureRollsBackToAus() {
        Mockito.doThrow(new IllegalStateException("start failed")).when(controlService).start(true);

        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.FULL, true));
        assertEquals("adminconsole.developer.error.wireguardEnableFailed", exception.getMessage());
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(service.isRoutingApiAvailable());
        assertFalse(ipv6State.get());
        Mockito.verify(controlService).stop();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void applyFullFirewallFailureRollsBackFullRuntimeAndIps() throws Exception {
        Mockito.doThrow(new IllegalStateException("firewall failed"))
                .doNothing().when(networkStateMachine).updateFirewall();

        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.FULL, true));
        assertEquals("adminconsole.developer.error.wireguardEnableFailed", exception.getMessage());
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(service.isEnabled());
        assertFalse(ipv6State.get());
        Mockito.verify(controlService).stop();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(networkStateMachine, Mockito.times(2)).updateFirewall();
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"AUS\""));
    }

    @Test
    void switchFromFullToAusStopsRuntimeKeepsDataAndRefreshesFirewall() throws Exception {
        service.applyMode(WireGuardExperimentMode.FULL, true);
        Mockito.clearInvocations(controlService, peerService, dataSource, networkStateMachine);

        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.AUS, false);

        Mockito.verify(controlService).stop();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(controlService, Mockito.never()).clearPrivateKey();
        Mockito.verify(peerService, Mockito.never()).deleteAllPeers();
        Mockito.verify(dataSource, Mockito.never()).delete(WireGuardEndpointConfig.class);
        assertEquals("AUS", status.getMode());
        assertFalse(status.isEnabled());
        assertFalse(service.isRoutingApiAvailable());
        assertFalse(ipv6State.get());
        assertEquals(ULA, prefixRef.get());
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"AUS\""));
    }

    @Test
    void failedDisableFromFullRestoresFullRuntime() {
        service.applyMode(WireGuardExperimentMode.FULL, true);
        Mockito.clearInvocations(controlService, dataSource, networkStateMachine);
        Mockito.doThrow(new IllegalStateException("stop failed")).when(controlService).stop();

        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.AUS, false));
        assertEquals("adminconsole.developer.error.wireguardDisableFailed", exception.getMessage());
        Mockito.verify(controlService).start(true);
        Mockito.verify(dataSource).setWireGuardServerState(true);
        Mockito.verify(dataSource).setWireGuardIpv6State(true);
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
        assertEquals(WireGuardExperimentMode.FULL, service.getMode());
        assertTrue(service.isRoutingApiAvailable());
        assertTrue(ipv6State.get());
    }

    @Test
    void applyLiteStartFailureRollsBackRuntimeStateAndMode() {
        Mockito.doThrow(new IllegalStateException("start failed")).when(controlService).start(false);

        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.LITE, true));
        assertEquals("adminconsole.developer.error.wireguardEnableFailed", exception.getMessage());
        assertEquals(500, exception.getHttpStatus().code());
        assertNotNull(exception.getCause());
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        Mockito.verify(controlService).stop();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void applyLitePersistenceFailureRollsBackAndStops() {
        Mockito.doThrow(new IllegalStateException("redis failed"))
                .when(dataSource).setWireGuardServerState(true);
        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.LITE, true));
        assertEquals("adminconsole.developer.error.wireguardEnableFailed", exception.getMessage());
        Mockito.verify(controlService).stop();
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void applyLiteFirewallFailureRollsBack() {
        Mockito.doThrow(new IllegalStateException("firewall failed"))
                .when(networkStateMachine).updateFirewall();
        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.LITE, true));
        assertEquals("adminconsole.developer.error.wireguardEnableFailed", exception.getMessage());
        Mockito.verify(controlService).stop();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
    }

    @Test
    void applyLiteRollsBackWhenRealFirewallRefreshReportsFailure() throws Exception {
        NetworkServices networkServices = Mockito.mock(NetworkServices.class);
        IpSets ipSets = Mockito.mock(IpSets.class);
        Mockito.when(dataSource.getCurrentNetworkState()).thenReturn(NetworkStateId.EXTERNAL_DHCP);
        Mockito.when(dataSource.getSSLEnabledState()).thenReturn(false);
        Mockito.when(ipSets.isSupportedByOperatingSystem()).thenReturn(false);
        Mockito.when(networkServices.enableFirewall(Mockito.anyBoolean(), Mockito.anyBoolean(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean())).thenReturn(false);
        NetworkStateMachine realStateMachine = new NetworkStateMachine(
                networkServices, dataSource,
                Mockito.mock(DnsEnableByDefaultChecker.class),
                Mockito.mock(EventLogger.class), ipSets, Mockito.mock(SslService.class),
                Mockito.mock(EblockerDnsServer.class), Mockito.mock(Ip6PrefixMonitor.class));
        WireGuardServerService realService = new WireGuardServerService(dataSource, peerService,
                controlService, realStateMachine, developerModeService, preflightService,
                new ObjectMapper(), tempDir.toString());

        ServiceException exception = assertThrows(ServiceException.class,
                () -> realService.applyMode(WireGuardExperimentMode.LITE, true));
        assertEquals("adminconsole.developer.error.wireguardEnableFailed", exception.getMessage());
        assertEquals(WireGuardExperimentMode.AUS, realService.getMode());
        assertFalse(realService.isEnabled());
        Mockito.verify(controlService).start(false);
        Mockito.verify(controlService).stop();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"AUS\""));
    }

    @Test
    void switchToAusStopsRuntimeAndKeepsPersistedPeersAndKeys() throws Exception {
        service.applyMode(WireGuardExperimentMode.LITE, true);
        Mockito.clearInvocations(controlService, peerService, dataSource, networkStateMachine);

        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.AUS, false);

        Mockito.verify(controlService).stop();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(networkStateMachine).updateFirewall();
        Mockito.verify(controlService, Mockito.never()).clearPrivateKey();
        Mockito.verify(peerService, Mockito.never()).deleteAllPeers();
        Mockito.verify(dataSource, Mockito.never()).delete(WireGuardEndpointConfig.class);
        assertEquals("AUS", status.getMode());
        assertFalse(status.isEnabled());
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"AUS\""));
    }

    @Test
    void failedDisableRestoresPreviousRuntime() {
        service.applyMode(WireGuardExperimentMode.LITE, true);
        Mockito.clearInvocations(controlService, dataSource, networkStateMachine);
        Mockito.doThrow(new IllegalStateException("stop failed")).when(controlService).stop();

        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.AUS, false));
        assertEquals("adminconsole.developer.error.wireguardDisableFailed", exception.getMessage());
        Mockito.verify(controlService).start(false);
        Mockito.verify(dataSource).setWireGuardServerState(true);
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
        assertEquals(WireGuardExperimentMode.LITE, service.getMode());
    }

    @Test
    void failedDisableDoesNotEnablePreviouslyDisabledLiteServer() throws Exception {
        writeModeFile("LITE");
        Mockito.doThrow(new IllegalStateException("start failed")).when(controlService).start(false);
        service.init();
        assertFalse(service.isEnabled());
        assertEquals(WireGuardExperimentMode.LITE, service.getMode());
        Mockito.clearInvocations(controlService, dataSource, networkStateMachine);
        Mockito.doThrow(new IllegalStateException("firewall failed")).when(networkStateMachine).updateFirewall();

        ServiceException exception = assertThrows(ServiceException.class,
                () -> service.applyMode(WireGuardExperimentMode.AUS, false));
        assertEquals("adminconsole.developer.error.wireguardDisableFailed", exception.getMessage());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(dataSource, Mockito.never()).setWireGuardServerState(true);
        assertEquals(WireGuardExperimentMode.LITE, service.getMode());
        assertFalse(service.isEnabled());
        assertTrue(Files.readString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME))
                .contains("\"LITE\""));
    }

    @Test
    void applyModeRechecksDeveloperModeInsideLock() {
        Mockito.when(developerModeService.isActive()).thenReturn(true, false);
        assertThrows(ForbiddenException.class, () -> service.applyMode(WireGuardExperimentMode.LITE, true));
        Mockito.verifyNoInteractions(controlService, peerService, networkStateMachine);
        Mockito.verify(dataSource, Mockito.never()).setWireGuardServerState(true);
    }

    @Test
    void resetRechecksDeveloperModeInsideLock() {
        Mockito.when(developerModeService.isActive()).thenReturn(true, false);
        assertThrows(ForbiddenException.class, () -> service.reset());
        Mockito.verifyNoInteractions(controlService, peerService, networkStateMachine);
        Mockito.verify(dataSource, Mockito.never()).setWireGuardServerState(false);
    }

    @Test
    void concurrentDeactivationDuringPreflightNeverLeavesLiteEnabled() throws Exception {
        ArgumentCaptor<Runnable> listenerCaptor = ArgumentCaptor.forClass(Runnable.class);
        Mockito.verify(developerModeService).addTeardownListener(listenerCaptor.capture());
        AtomicBoolean active = new AtomicBoolean(true);
        Mockito.when(developerModeService.isActive()).thenAnswer(invocation -> active.get());
        CountDownLatch preflightEntered = new CountDownLatch(1);
        CountDownLatch releasePreflight = new CountDownLatch(1);
        Mockito.when(preflightService.evaluate(Mockito.any(), Mockito.any())).thenAnswer(invocation -> {
            preflightEntered.countDown();
            assertTrue(releasePreflight.await(5, TimeUnit.SECONDS));
            return report(invocation.getArgument(0), invocation.getArgument(1), List.of());
        });
        AtomicReference<Throwable> applyFailure = new AtomicReference<>();
        Thread applyThread = new Thread(() -> {
            try {
                service.applyMode(WireGuardExperimentMode.LITE, true);
            } catch (Throwable t) {
                applyFailure.set(t);
            }
        }, "wg-apply");
        applyThread.start();
        assertTrue(preflightEntered.await(5, TimeUnit.SECONDS));
        active.set(false);
        Thread deactivateThread = new Thread(listenerCaptor.getValue(), "wg-deactivate");
        deactivateThread.start();
        releasePreflight.countDown();
        applyThread.join(5000);
        deactivateThread.join(5000);
        assertFalse(applyThread.isAlive());
        assertFalse(deactivateThread.isAlive());
        assertTrue(applyFailure.get() instanceof ForbiddenException);
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(service.isEnabled());
        assertFalse(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
        Mockito.verify(controlService, Mockito.never()).init(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(peerService, Mockito.never()).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        Mockito.verify(controlService, Mockito.atLeastOnce()).stop();
        Mockito.verify(controlService, Mockito.atLeastOnce()).clearPrivateKey();
    }

    @Test
    void idempotentApplyLiteDoesNotRestartRunningServer() {
        service.applyMode(WireGuardExperimentMode.LITE, true);
        Mockito.clearInvocations(controlService, peerService, dataSource, networkStateMachine);

        WireGuardServerStatusView status = service.applyMode(WireGuardExperimentMode.LITE, false);
        assertTrue(status.isEnabled());
        Mockito.verify(controlService, Mockito.never()).init(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(peerService, Mockito.never()).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        Mockito.verifyNoInteractions(networkStateMachine);
    }

    @Test
    void concurrentDeactivationDuringFullPreflightNeverLeavesFullEnabled() throws Exception {
        ArgumentCaptor<Runnable> listenerCaptor = ArgumentCaptor.forClass(Runnable.class);
        Mockito.verify(developerModeService).addTeardownListener(listenerCaptor.capture());
        AtomicBoolean active = new AtomicBoolean(true);
        Mockito.when(developerModeService.isActive()).thenAnswer(invocation -> active.get());
        CountDownLatch preflightEntered = new CountDownLatch(1);
        CountDownLatch releasePreflight = new CountDownLatch(1);
        Mockito.when(preflightService.evaluate(Mockito.any(), Mockito.any())).thenAnswer(invocation -> {
            preflightEntered.countDown();
            assertTrue(releasePreflight.await(5, TimeUnit.SECONDS));
            return report(invocation.getArgument(0), invocation.getArgument(1), List.of());
        });
        AtomicReference<Throwable> applyFailure = new AtomicReference<>();
        Thread applyThread = new Thread(() -> {
            try {
                service.applyMode(WireGuardExperimentMode.FULL, true);
            } catch (Throwable t) {
                applyFailure.set(t);
            }
        }, "wg-apply-full");
        applyThread.start();
        assertTrue(preflightEntered.await(5, TimeUnit.SECONDS));
        active.set(false);
        Thread deactivateThread = new Thread(listenerCaptor.getValue(), "wg-deactivate-full");
        deactivateThread.start();
        releasePreflight.countDown();
        applyThread.join(5000);
        deactivateThread.join(5000);
        assertFalse(applyThread.isAlive());
        assertFalse(deactivateThread.isAlive());
        assertTrue(applyFailure.get() instanceof ForbiddenException);
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(service.isEnabled());
        assertFalse(service.isRoutingApiAvailable());
        assertEquals(null, prefixRef.get());
        assertFalse(ipv6State.get());
        assertFalse(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
        Mockito.verify(controlService, Mockito.never()).ensureUla();
        Mockito.verify(controlService, Mockito.never()).init(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
        Mockito.verify(peerService, Mockito.never()).reconcilePeers(Mockito.anyBoolean(), Mockito.any());
        Mockito.verify(controlService, Mockito.atLeastOnce()).stop();
        Mockito.verify(controlService, Mockito.atLeastOnce()).clearPrivateKey();
    }

    @Test
    void resetWipesPeersEndpointKeysIpv6StateAndRefreshesFirewall() throws Exception {
        service.applyMode(WireGuardExperimentMode.FULL, true);

        WireGuardServerStatusView status = service.reset();

        Mockito.verify(controlService).stop();
        Mockito.verify(controlService).clearPrivateKey();
        Mockito.verify(peerService).deleteAllPeers();
        Mockito.verify(dataSource).delete(WireGuardEndpointConfig.class);
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(dataSource).deleteWireGuardIpv6Prefix();
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
        assertEquals("AUS", status.getMode());
        assertFalse(status.isEnabled());
        assertFalse(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
        assertEquals(null, prefixRef.get());
        assertFalse(ipv6State.get());
    }

    @Test
    void resetRequiresActiveDeveloperMode() {
        Mockito.when(developerModeService.isActive()).thenReturn(false);
        assertThrows(ForbiddenException.class, () -> service.reset());
        Mockito.verifyNoInteractions(controlService, peerService, dataSource, networkStateMachine);
    }

    @Test
    void applyModeRequiresActiveDeveloperMode() {
        Mockito.when(developerModeService.isActive()).thenReturn(false);
        assertThrows(ForbiddenException.class,
                () -> service.applyMode(WireGuardExperimentMode.LITE, true));
        Mockito.verifyNoInteractions(controlService, peerService, dataSource, networkStateMachine);
    }

    @Test
    void developerModeTeardownListenerWipesState() throws Exception {
        ArgumentCaptor<Runnable> listenerCaptor = ArgumentCaptor.forClass(Runnable.class);
        Mockito.verify(developerModeService).addTeardownListener(listenerCaptor.capture());
        service.applyMode(WireGuardExperimentMode.LITE, true);

        listenerCaptor.getValue().run();

        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        Mockito.verify(controlService, Mockito.atLeastOnce()).clearPrivateKey();
        Mockito.verify(peerService).deleteAllPeers();
        Mockito.verify(dataSource).delete(WireGuardEndpointConfig.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).setWireGuardServerState(false);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).setWireGuardIpv6State(false);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).deleteWireGuardIpv6Prefix();
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
        assertFalse(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
    }

    @Test
    void wipeForRestoreWipesAndPropagatesFailure() {
        prefixRef.set(ULA);
        ipv6State.set(true);
        Mockito.doThrow(new IllegalStateException("delete failed")).when(peerService).deleteAllPeers();
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.wipeForRestore());
        assertTrue(exception.getMessage().contains("Could not completely wipe WireGuard state"));
        Mockito.verify(controlService).clearPrivateKey();
        Mockito.verify(dataSource).setWireGuardServerState(false);
        Mockito.verify(dataSource).setWireGuardIpv6State(false);
        Mockito.verify(dataSource).deleteWireGuardIpv6Prefix();
        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertEquals(null, prefixRef.get());
        assertFalse(ipv6State.get());
    }

    @Test
    void statusIncludesRuntimeIpv6CapabilitiesAndNoSecrets() throws Exception {
        WireGuardStatus runtime = new WireGuardStatus("wg0", "active", "up", 1, "");
        runtime.setModuleAvailable(true);
        runtime.setToolsAvailable(true);
        runtime.setPeerTelemetry(List.of(new WireGuardPeerTelemetry(PUBLIC_KEY, 100L, 200L, 300L)));
        Mockito.when(controlService.getStatus()).thenReturn(runtime);
        Mockito.when(peerService.getPeers()).thenReturn(List.of(new WireGuardPeer()));
        Mockito.when(peerService.countAuthorizedPeers()).thenReturn(1);
        WireGuardIpv6Status ipv6 = new WireGuardIpv6Status();
        ipv6.setFeatureEnabled(true);
        ipv6.setGlobalAddressPresent(true);
        ipv6.setForwardingEnabled(true);
        ipv6.setNatAvailable(true);
        ipv6.setAvailable(true);
        ipv6.setLeakWarning(true);
        ipv6.setPrefix(ULA);
        Mockito.when(preflightService.getIpv6Status(WireGuardExperimentMode.LITE)).thenReturn(ipv6);
        service.applyMode(WireGuardExperimentMode.LITE, true);

        WireGuardServerStatusView status = service.getStatus();
        assertEquals("LITE", status.getMode());
        assertTrue(status.isEnabled());
        assertEquals(PUBLIC_KEY, status.getServerPublicKey());
        assertEquals(1, status.getPeerCount());
        assertEquals(1, status.getAuthorizedPeerCount());
        assertEquals(0, status.getDeniedPeerCount());
        assertEquals(1, status.getRuntime().getPeerTelemetry().size());
        assertTrue(status.getIpv6().isAvailable());
        assertTrue(status.getIpv6().isLeakWarning());
        assertFalse(status.getIpv6().isDnsPushed());
        assertFalse(status.getCapabilities().isRoutingApi());
        assertFalse(status.getCapabilities().isIpv6Tunnel());
        assertFalse(status.getCapabilities().isDnsPush());
        assertEquals(2, status.getCapabilities().getPhase());
        assertEquals(1420, status.getMtu());
        assertFalse(status.isDnsPushed());
        assertTrue(status.getDnsServers().isEmpty());
        assertFalse(status.getIpv6().isRoutingApi());

        String json = new ObjectMapper().writeValueAsString(status);
        assertFalse(json.contains("privateKey"));
        assertFalse(json.contains("presharedKey"));
    }

    @Test
    void statusReportsAuthorizedAndDeniedPeerCounts() {
        Mockito.when(peerService.getPeers()).thenReturn(List.of(new WireGuardPeer(), new WireGuardPeer()));
        Mockito.when(peerService.countAuthorizedPeers()).thenReturn(1);

        WireGuardServerStatusView status = service.getStatus();

        assertEquals(2, status.getPeerCount());
        assertEquals(1, status.getAuthorizedPeerCount());
        assertEquals(1, status.getDeniedPeerCount());
    }

    @Test
    void statusToleratesMissingHelperAndPublicKey() {
        Mockito.when(controlService.getStatus()).thenThrow(new IllegalStateException("missing"));
        Mockito.when(controlService.getPublicKey()).thenThrow(new IllegalStateException("missing"));
        WireGuardServerStatusView status = service.getStatus();
        assertNotNull(status.getRuntime());
        assertEquals("status-unavailable", status.getRuntime().getError());
        assertEquals(null, status.getServerPublicKey());
        assertFalse(status.isEnabled());
    }

    @Test
    void routingApiIsAvailableOnlyInFullMode() throws Exception {
        assertFalse(service.isRoutingApiAvailable());
        service.applyMode(WireGuardExperimentMode.LITE, true);
        assertFalse(service.isRoutingApiAvailable());
        assertFalse(service.getStatus().getCapabilities().isRoutingApi());
        service.applyMode(WireGuardExperimentMode.FULL, true);
        assertTrue(service.isRoutingApiAvailable());
        assertTrue(service.getStatus().getCapabilities().isRoutingApi());
        service.applyMode(WireGuardExperimentMode.LITE, false);
        assertFalse(service.isRoutingApiAvailable());
        assertFalse(service.getStatus().getCapabilities().isRoutingApi());
    }

    @Test
    void developerModeTeardownListenerWipesFullState() throws Exception {
        ArgumentCaptor<Runnable> listenerCaptor = ArgumentCaptor.forClass(Runnable.class);
        Mockito.verify(developerModeService).addTeardownListener(listenerCaptor.capture());
        service.applyMode(WireGuardExperimentMode.FULL, true);

        listenerCaptor.getValue().run();

        assertEquals(WireGuardExperimentMode.AUS, service.getMode());
        assertFalse(service.isRoutingApiAvailable());
        assertFalse(ipv6State.get());
        assertEquals(null, prefixRef.get());
        Mockito.verify(controlService, Mockito.atLeastOnce()).stop();
        Mockito.verify(controlService, Mockito.atLeastOnce()).clearPrivateKey();
        Mockito.verify(peerService).deleteAllPeers();
        Mockito.verify(dataSource).delete(WireGuardEndpointConfig.class);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).setWireGuardServerState(false);
        Mockito.verify(dataSource, Mockito.atLeastOnce()).setWireGuardIpv6State(false);
        Mockito.verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
        assertFalse(Files.exists(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME)));
    }

    @Test
    void providerActiveBlocksServerActivationWith409WhileAusRemainsAllowed() {
        WireGuardProviderService provider = Mockito.mock(WireGuardProviderService.class);
        Mockito.when(provider.isAnyProfileEnabledOrActive()).thenReturn(true);
        WireGuardServerService withProvider = new WireGuardServerService(dataSource, peerService,
                controlService, networkStateMachine, developerModeService, preflightService,
                new ObjectMapper(), tempDir.toString(), () -> provider);

        WireGuardModeConflictException lite = assertThrows(WireGuardModeConflictException.class,
                () -> withProvider.applyMode(WireGuardExperimentMode.LITE, true));
        assertEquals("wireguard_provider_active", lite.getCode());
        assertEquals("wireguard_provider_active", lite.getReport().getError());
        WireGuardModeConflictException full = assertThrows(WireGuardModeConflictException.class,
                () -> withProvider.applyMode(WireGuardExperimentMode.FULL, true));
        assertEquals("wireguard_provider_active", full.getCode());
        assertEquals(WireGuardExperimentMode.AUS, withProvider.getMode());
        Mockito.verify(controlService, Mockito.never()).init(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());

        WireGuardServerStatusView status = withProvider.applyMode(WireGuardExperimentMode.AUS, false);
        assertEquals("AUS", status.getMode());
    }

    @Test
    void finalProviderRecheckConflictRollsBackWithoutApplyFailedLastError() {
        WireGuardProviderService provider = Mockito.mock(WireGuardProviderService.class);
        // First two checks pass (initial + post-preflight); the final re-check
        // immediately before wg0 start loses the race to the provider.
        Mockito.when(provider.isAnyProfileEnabledOrActive()).thenReturn(false, false, true);
        WireGuardServerService withProvider = new WireGuardServerService(dataSource, peerService,
                controlService, networkStateMachine, developerModeService, preflightService,
                new ObjectMapper(), tempDir.toString(), () -> provider);

        WireGuardModeConflictException conflict = assertThrows(WireGuardModeConflictException.class,
                () -> withProvider.applyMode(WireGuardExperimentMode.LITE, true));
        assertEquals("wireguard_provider_active", conflict.getCode());
        assertEquals(WireGuardExperimentMode.AUS, withProvider.getMode());
        assertFalse(withProvider.isEnabled());
        assertNull(withProvider.getStatus().getLastError());
        Mockito.verify(controlService).init(false);
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
    }

    @Test
    void providerCheckFailureFailsClosedAndBlocksServerActivation() {
        WireGuardProviderService provider = Mockito.mock(WireGuardProviderService.class);
        Mockito.when(provider.isAnyProfileEnabledOrActive()).thenThrow(new IllegalStateException("provider check failed"));
        WireGuardServerService withProvider = new WireGuardServerService(dataSource, peerService,
                controlService, networkStateMachine, developerModeService, preflightService,
                new ObjectMapper(), tempDir.toString(), () -> provider);

        assertThrows(IllegalStateException.class,
                () -> withProvider.applyMode(WireGuardExperimentMode.LITE, true));
        assertEquals(WireGuardExperimentMode.AUS, withProvider.getMode());
        Mockito.verify(controlService, Mockito.never()).init(Mockito.anyBoolean());
        Mockito.verify(controlService, Mockito.never()).start(Mockito.anyBoolean());
    }

    private void writeModeFile(String mode) throws Exception {
        Files.writeString(tempDir.resolve(WireGuardServerService.MODE_FILE_NAME),
                "{\"mode\":\"" + mode + "\"}", StandardCharsets.UTF_8);
    }

    private WireGuardPreflightReport report(WireGuardExperimentMode target, WireGuardExperimentMode current,
                                             List<WireGuardPreflightCheck> failingOrWarningChecks) {
        WireGuardPreflightReport report = new WireGuardPreflightReport();
        report.setTargetMode(target != null ? target.name() : "AUS");
        report.setCurrentMode(current != null ? current.name() : "AUS");
        List<WireGuardPreflightCheck> checks = new ArrayList<>(failingOrWarningChecks);
        report.setChecks(checks);
        report.setBlocked(checks.stream().anyMatch(c -> WireGuardPreflightCheck.FAIL.equals(c.getStatus())));
        report.setWarnings((int) checks.stream().filter(c -> WireGuardPreflightCheck.WARN.equals(c.getStatus())).count());
        report.setPassed(!report.isBlocked());
        report.setRequiresConfirmation(!report.isBlocked() && report.getWarnings() > 0);
        return report;
    }

    private WireGuardStatus runtimeStatus() {
        WireGuardStatus status = new WireGuardStatus("wg0", "inactive", "down", 0, "");
        status.setModuleAvailable(true);
        status.setToolsAvailable(true);
        return status;
    }
}
