package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeStatus;
import org.eblocker.server.common.data.wireguard.WireGuardProviderState;
import org.eblocker.server.common.data.wireguard.WireGuardProviderTelemetry;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.WireGuardProviderSystemProbe;
import org.eblocker.server.common.openvpn.RoutingController;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.http.model.WireGuardProviderClientConfigView;
import org.eblocker.server.http.model.WireGuardProviderDeviceConflict;
import org.eblocker.server.http.model.WireGuardProviderImportResult;
import org.eblocker.server.http.model.WireGuardProviderKeypairResponse;
import org.eblocker.server.http.model.WireGuardProviderPreflightReport;
import org.eblocker.server.http.model.WireGuardProviderProfileView;
import org.eblocker.server.http.model.WireGuardProviderRoutingRequest;
import org.eblocker.server.http.model.WireGuardProviderStatusView;
import org.eblocker.server.http.model.WireGuardPreflightCheck;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WireGuardProviderServiceTest {

    private static final String PRIVATE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PUBLIC_KEY = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String ROTATED_PRIVATE_KEY = "EEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEEE=";
    private static final String ROTATED_PUBLIC_KEY = "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF=";
    private static final String PEER_KEY = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
    private static final String PEER_KEY_2 = "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD=";
    private static final String PSK = "GGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGGG=";

    private DataSource dataSource;
    private DeveloperModeService developerModeService;
    private WireGuardServerService serverService;
    private WireGuardProviderControlService controlService;
    private WireGuardProviderValidator validator;
    private WireGuardProviderConfParser confParser;
    private RoutingController routingController;
    private SquidConfigController squidConfigController;
    private NetworkStateMachine networkStateMachine;
    private DeviceService deviceService;
    private AnonymousService anonymousService;
    private WireGuardProviderSystemProbe systemProbe;
    private WireGuardProviderService service;

    private final Map<Class<?>, Object> singletons = new HashMap<>();
    private final Map<Class<?>, Map<Integer, Object>> stores = new HashMap<>();
    private final Map<Class<?>, Integer> sequences = new HashMap<>();
    private final List<Device> devices = new ArrayList<>();
    private final AtomicReference<WireGuardProviderRuntimeStatus> helperStatus = new AtomicReference<>();
    private final AtomicBoolean helperUpShouldFail = new AtomicBoolean(false);
    private final AtomicLong routeSequence = new AtomicLong(6);

    @BeforeEach
    void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        Mockito.when(dataSource.save((Object) Mockito.any())).thenAnswer(inv -> {
            Object entity = inv.getArgument(0);
            singletons.put(entity.getClass(), entity);
            return entity;
        });
        Mockito.when(dataSource.get(any(Class.class))).thenAnswer(inv -> singletons.get(inv.getArgument(0)));
        Mockito.when(dataSource.save(any(), anyInt())).thenAnswer(inv -> {
            Object entity = inv.getArgument(0);
            int id = inv.getArgument(1);
            stores.computeIfAbsent(entity.getClass(), k -> new HashMap<>()).put(id, entity);
            return entity;
        });
        Mockito.when(dataSource.get(any(Class.class), anyInt())).thenAnswer(inv -> {
            Class<?> type = inv.getArgument(0);
            int id = inv.getArgument(1);
            return stores.getOrDefault(type, Map.of()).get(id);
        });
        Mockito.when(dataSource.getAll(any(Class.class))).thenAnswer(inv -> {
            Class<?> type = inv.getArgument(0);
            return new ArrayList<>(stores.getOrDefault(type, Map.of()).values());
        });
        Mockito.doAnswer(inv -> {
            Class<?> type = inv.getArgument(0);
            int id = inv.getArgument(1);
            stores.getOrDefault(type, Map.of()).remove(id);
            return null;
        }).when(dataSource).delete(any(Class.class), anyInt());
        Mockito.doAnswer(inv -> {
            stores.remove(inv.getArgument(0));
            return null;
        }).when(dataSource).deleteAll(any(Class.class));
        Mockito.when(dataSource.nextId(any(Class.class))).thenAnswer(inv -> {
            Class<?> type = inv.getArgument(0);
            int next = sequences.getOrDefault(type, 0) + 1;
            sequences.put(type, next);
            return next;
        });
        Mockito.doAnswer(inv -> {
            sequences.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(dataSource).setIdSequence(any(Class.class), anyInt());

        developerModeService = Mockito.mock(DeveloperModeService.class);
        when(developerModeService.isActive()).thenReturn(true);
        serverService = Mockito.mock(WireGuardServerService.class);
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.AUS);
        controlService = Mockito.mock(WireGuardProviderControlService.class);
        when(controlService.deriveOrGenerateKeypair(any())).thenAnswer(inv -> {
            String supplied = inv.getArgument(0);
            if (supplied == null) {
                return new WireGuardProviderControlService.Keypair(PRIVATE_KEY, PUBLIC_KEY);
            }
            if (ROTATED_PRIVATE_KEY.equals(supplied)) {
                return new WireGuardProviderControlService.Keypair(ROTATED_PRIVATE_KEY, ROTATED_PUBLIC_KEY);
            }
            return new WireGuardProviderControlService.Keypair(supplied, PUBLIC_KEY);
        });
        helperStatus.set(helperStatus(1700000000L, 1234L, 5678L));
        when(controlService.getStatus()).thenAnswer(inv -> helperStatus.get());
        Mockito.doAnswer(inv -> {
            if (helperUpShouldFail.get()) {
                throw new IllegalStateException("helper failed");
            }
            return null;
        }).when(controlService).up(any(), anyInt(), anyInt());

        validator = new WireGuardProviderValidator();
        confParser = new WireGuardProviderConfParser(validator);
        routingController = Mockito.mock(RoutingController.class);
        when(routingController.createWireGuardProviderRoute()).thenAnswer(inv -> (int) routeSequence.incrementAndGet());
        when(routingController.hasAvailableRoute()).thenReturn(true);
        squidConfigController = Mockito.mock(SquidConfigController.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        deviceService = Mockito.mock(DeviceService.class);
        when(deviceService.getDevices(false)).thenAnswer(inv -> new ArrayList<>(devices));
        Mockito.when(deviceService.getDeviceById(anyString())).thenAnswer(inv -> {
            String id = inv.getArgument(0);
            return devices.stream().filter(d -> id.equals(d.getId())).findFirst().orElse(null);
        });
        anonymousService = Mockito.mock(AnonymousService.class);
        systemProbe = Mockito.mock(WireGuardProviderSystemProbe.class);
        when(systemProbe.resolveHost(anyString())).thenReturn(List.of("203.0.113.10"));
        when(systemProbe.isWanRoutable(anyString())).thenReturn(true);
        when(systemProbe.isKernelModuleAvailable()).thenReturn(true);
        when(systemProbe.areToolsAvailable()).thenReturn(true);

        service = new WireGuardProviderService(dataSource, developerModeService, serverService,
                controlService, validator, confParser, routingController, squidConfigController,
                networkStateMachine, deviceService, anonymousService, systemProbe, 60L, 10L);

        Device device = new Device();
        device.setId("dev1");
        device.setName("Laptop");
        devices.add(device);
    }

    private WireGuardProviderRuntimeStatus helperStatus(long handshakeEpoch, long rx, long tx) {
        WireGuardProviderRuntimeStatus status = new WireGuardProviderRuntimeStatus();
        status.setIface("wg1");
        status.setWg("up");
        status.setPeers(1);
        status.setModuleAvailable(true);
        status.setToolsAvailable(true);
        WireGuardProviderTelemetry telemetry = new WireGuardProviderTelemetry();
        telemetry.setPublicKey(PEER_KEY);
        telemetry.setLatestHandshakeEpochSeconds(handshakeEpoch);
        telemetry.setRxBytes(rx);
        telemetry.setTxBytes(tx);
        status.setPeerTelemetry(List.of(telemetry));
        return status;
    }

    private WireGuardProviderProfile profile(int id) {
        WireGuardProviderProfile profile = new WireGuardProviderProfile();
        profile.setId(id);
        profile.setName("Work");
        profile.setPrivateKey(PRIVATE_KEY);
        profile.setPublicKey(PUBLIC_KEY);
        profile.setAddresses(List.of("10.99.0.2/32"));
        profile.setDnsMode(WireGuardProviderDnsMode.DEFAULT);
        profile.setRoutingMode(WireGuardProviderRoutingMode.FULL_TUNNEL);
        profile.setKillSwitch(true);
        profile.setDeviceIds(new java.util.LinkedHashSet<>(Set.of("dev1")));
        WireGuardProviderPeer peer = new WireGuardProviderPeer();
        peer.setPublicKey(PEER_KEY);
        peer.setEndpoint("vpn.example.com");
        peer.setPort(51820);
        peer.setPersistentKeepalive(25);
        profile.setPeers(new ArrayList<>(List.of(peer)));
        return profile;
    }

    private WireGuardProviderProfile storeProfile(WireGuardProviderProfile profile) {
        stores.computeIfAbsent(WireGuardProviderProfile.class, k -> new HashMap<>()).put(profile.getId(), profile);
        sequences.merge(WireGuardProviderProfile.class, profile.getId(), Math::max);
        return profile;
    }

    private WireGuardProviderRuntimeState runtimeState() {
        return (WireGuardProviderRuntimeState) singletons.get(WireGuardProviderRuntimeState.class);
    }

    private String json(String extra) {
        return "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY + "\",\"endpoint\":\"vpn.example.com\",\"port\":51820}]"
                + (extra == null || extra.isEmpty() ? "" : "," + extra) + "}";
    }

    @Test
    void enableSuccessInstallsRoutesFirewallSquidAndReportsConnected() {
        WireGuardProviderProfile profile = storeProfile(profile(1));
        WireGuardProviderStatusView status = service.enableProfile(1);

        assertEquals("CONNECTED", status.getState());
        assertTrue(status.isEnabled());
        assertEquals(1, status.getActiveProfileId());
        assertEquals("Work", status.getActiveProfileName());
        assertEquals(7, status.getRoute());
        assertTrue(status.getHelper().isUp());
        assertEquals(1234L, status.getRxBytes());
        assertEquals(5678L, status.getTxBytes());
        assertNotNull(status.getLatestHandshakeEpochSeconds());
        assertEquals("AUS", status.getServerMode());
        assertEquals("3a", status.getCapabilities().getPhase());
        assertTrue(status.getCapabilities().isIpv4Tunnel());
        assertFalse(status.getCapabilities().isIpv6Tunnel());
        assertFalse(status.getCapabilities().isDnsResolver());
        assertFalse(status.getCapabilities().isProfileSwitching());
        assertFalse(status.isDnsResolverAttached());
        assertFalse(status.isIpv6Blocked());
        assertTrue(profile.isEnabled());

        verify(controlService).up(eq(profile), eq(7), eq(1420));
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"), eq(List.of("0.0.0.0/0")));
        verify(squidConfigController).updateWireGuardProviderDevicesAcl(eq(1), any());
        verify(squidConfigController).updateSquidConfig();
        verify(networkStateMachine, times(2)).updateFirewall();
        WireGuardProviderRuntimeState runtime = runtimeState();
        assertEquals("CONNECTED", runtime.getState());
        assertTrue(runtime.isMarksActive());
        assertFalse(runtime.isGuardActive());
        assertEquals(7, runtime.getRoute());
    }

    @Test
    void enableRejectedWhenServerModeActive() {
        storeProfile(profile(1));
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.LITE);
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(1));
        assertEquals(409, exception.getHttpStatus());
        assertEquals("wireguard_server_active", exception.getResponse().getError());
        assertEquals("adminconsole.developer.error.wireguardProviderServerActive",
                exception.getResponse().getMessageKey());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
        assertFalse(storedProfile(1).isEnabled());
    }

    @Test
    void enableRejectsIpv6ProfileInPhase3a() {
        WireGuardProviderProfile profile = profile(1);
        profile.setAddresses(List.of("10.99.0.2/32", "fd00::2/128"));
        storeProfile(profile);
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(1));
        assertEquals(409, exception.getHttpStatus());
        assertEquals("profile_invalid", exception.getResponse().getError());
        assertEquals("ipv6_runtime_deferred", exception.getResponse().getReason());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
    }

    @Test
    void enableRejectsSecondProfileWhileAnotherActive() {
        storeProfile(profile(1));
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        storeProfile(second);
        service.enableProfile(1);
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(2));
        assertEquals(409, exception.getHttpStatus());
        assertEquals("profile_active", exception.getResponse().getError());
        assertEquals("profile_switching_deferred", exception.getResponse().getReason());
    }

    @Test
    void enableHandshakeTimeoutRollsBackEverything() {
        storeProfile(profile(1));
        helperStatus.set(helperStatus(0L, 0L, 0L));
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(1));
        assertEquals(409, exception.getHttpStatus());
        assertEquals("handshake_failed", exception.getResponse().getError());
        assertEquals("handshake_timeout", exception.getResponse().getReason());
        assertFalse(storedProfile(1).isEnabled());
        verify(controlService).down();
        verify(routingController).deleteWireGuardProviderRoute(7);
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(1);
        verify(networkStateMachine, times(2)).updateFirewall();
        WireGuardProviderRuntimeState runtime = runtimeState();
        assertEquals("ERROR", runtime.getState());
        assertEquals("handshake_timeout", runtime.getLastError());
        assertNull(runtime.getActiveProfileId());
        assertFalse(runtime.isMarksActive());
        assertFalse(runtime.isGuardActive());
        WireGuardProviderStatusView status = service.getStatus();
        assertEquals("ERROR", status.getState());
        assertEquals("handshake_timeout", status.getLastError());
        assertFalse(status.isEnabled());
    }

    @Test
    void enableHelperUpFailureRollsBack() {
        storeProfile(profile(1));
        helperUpShouldFail.set(true);
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(1));
        assertEquals("handshake_failed", exception.getResponse().getError());
        assertEquals("helper_up_failed", exception.getResponse().getReason());
        assertFalse(storedProfile(1).isEnabled());
        verify(controlService).down();
        verify(routingController).deleteWireGuardProviderRoute(7);
        assertEquals("ERROR", runtimeState().getState());
        assertEquals("helper_up_failed", runtimeState().getLastError());
    }

    @Test
    void disableIsIntentionalFailOpenAndCleansRuntime() {
        storeProfile(profile(1));
        service.enableProfile(1);
        WireGuardProviderStatusView status = service.disableProfile(1);
        assertEquals("DISABLED", status.getState());
        assertFalse(status.isEnabled());
        assertFalse(storedProfile(1).isEnabled());
        verify(controlService).down();
        verify(routingController).deleteWireGuardProviderRoute(7);
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(1);
        verify(squidConfigController, times(2)).updateSquidConfig();
        verify(networkStateMachine, times(3)).updateFirewall();
        WireGuardProviderRuntimeState runtime = runtimeState();
        assertEquals("DISABLED", runtime.getState());
        assertNull(runtime.getRoute());
        assertFalse(runtime.isMarksActive());
        assertFalse(runtime.isGuardActive());
    }

    @Test
    void disablingInactiveProfileLeavesActiveTunnelIntact() {
        storeProfile(profile(1));
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        second.setDeviceIds(new java.util.LinkedHashSet<>());
        storeProfile(second);
        service.enableProfile(1);
        Mockito.clearInvocations(controlService, routingController, squidConfigController, networkStateMachine);

        WireGuardProviderStatusView status = service.disableProfile(2);
        assertEquals("CONNECTED", status.getState());
        assertEquals(1, status.getActiveProfileId());
        assertTrue(storedProfile(1).isEnabled());
        assertFalse(storedProfile(2).isEnabled());
        assertEquals("CONNECTED", runtimeState().getState());
        assertEquals(7, runtimeState().getRoute());
        verify(controlService, never()).down();
        verify(routingController, never()).deleteWireGuardProviderRoute(anyInt());
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(2);
        verify(squidConfigController, never()).clearWireGuardProviderDevicesAcl(1);
        verify(networkStateMachine, never()).updateFirewall();

        WireGuardProviderStatusView disabled = service.disableProfile(1);
        assertEquals("DISABLED", disabled.getState());
        assertFalse(storedProfile(1).isEnabled());
        verify(controlService).down();
        verify(routingController).deleteWireGuardProviderRoute(7);
    }

    @Test
    void forceReassignBetweenProviderProfilesRefreshesSourceActiveAcl() {
        Device dev2 = new Device();
        dev2.setId("dev2");
        dev2.setName("Phone");
        devices.add(dev2);
        WireGuardProviderProfile first = profile(1);
        first.setDeviceIds(new java.util.LinkedHashSet<>(List.of("dev1", "dev2")));
        storeProfile(first);
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        second.setDeviceIds(new java.util.LinkedHashSet<>());
        storeProfile(second);
        service.enableProfile(1);
        Mockito.clearInvocations(squidConfigController, networkStateMachine);

        WireGuardProviderProfileView view = (WireGuardProviderProfileView) service.setDevices(
                2, List.of("dev1"), true);
        assertEquals(Set.of("dev1"), view.getDeviceIds());
        assertEquals(Set.of("dev2"), storedProfile(1).getDeviceIds());
        assertEquals(List.of("dev2"), runtimeState().getDeviceIds());
        assertEquals("CONNECTED", runtimeState().getState());
        assertEquals(7, runtimeState().getRoute());

        ArgumentCaptor<Set<Device>> devicesCaptor = ArgumentCaptor.forClass(Set.class);
        verify(squidConfigController).updateWireGuardProviderDevicesAcl(eq(1), devicesCaptor.capture());
        assertEquals(Set.of("dev2"), devicesCaptor.getValue().stream()
                .map(Device::getId).collect(Collectors.toSet()));
        verify(squidConfigController).updateSquidConfig();
        verify(networkStateMachine).updateFirewall();
    }

    @Test
    void restartDoubleFailureKeepsGuardInputsAndDisableCleansRuntime() {
        storeProfile(profile(1));
        service.enableProfile(1);
        Mockito.clearInvocations(controlService, routingController, networkStateMachine);
        Mockito.doThrow(new IllegalStateException("up failed")).when(controlService).up(any(), anyInt(), anyInt());
        WireGuardProviderRoutingRequest routing = new WireGuardProviderRoutingRequest();
        routing.setRoutingMode("LAN_ONLY");
        routing.setCustomAllowedIps(List.of());
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.updateRouting(1, routing));
        assertEquals("handshake_failed", exception.getResponse().getError());
        assertEquals("profile_restart_failed", exception.getResponse().getReason());
        verify(controlService, times(2)).up(any(), anyInt(), anyInt());
        verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();

        WireGuardProviderRuntimeState runtime = runtimeState();
        assertEquals("ERROR", runtime.getState());
        assertEquals(1, runtime.getActiveProfileId());
        assertEquals("Work", runtime.getActiveProfileName());
        assertEquals(7, runtime.getRoute());
        assertTrue(runtime.isGuardActive());
        assertTrue(runtime.isKillSwitch());
        assertFalse(runtime.isMarksActive());
        assertEquals(List.of("dev1"), runtime.getDeviceIds());
        assertEquals(List.of("0.0.0.0/0"), runtime.getEffectiveIpv4Cidrs());
        assertEquals("FULL_TUNNEL", runtime.getRoutingMode());
        assertEquals("profile_restart_failed", runtime.getLastError());
        WireGuardProviderStatusView status = service.getStatus();
        assertEquals("ERROR", status.getState());
        assertTrue(status.isGuardActive());
        assertTrue(status.isKillSwitchActive());
        assertEquals(List.of("dev1"), status.getAssignedDeviceIds());

        Mockito.clearInvocations(controlService, routingController, networkStateMachine);
        WireGuardProviderStatusView disabled = service.disableProfile(1);
        assertEquals("DISABLED", disabled.getState());
        verify(controlService).down();
        verify(routingController).deleteWireGuardProviderRoute(7);
        assertEquals("DISABLED", runtimeState().getState());
        assertNull(runtimeState().getRoute());
        assertFalse(runtimeState().isGuardActive());
    }

    @Test
    void errorStateGuardInputsFollowRoutingAndDeviceEditsAndForceReassign() {
        storeProfile(profile(1));
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        second.setDeviceIds(new java.util.LinkedHashSet<>());
        storeProfile(second);
        service.enableProfile(1);
        Mockito.clearInvocations(controlService, routingController, networkStateMachine);
        Mockito.doThrow(new IllegalStateException("up failed")).when(controlService).up(any(), anyInt(), anyInt());
        WireGuardProviderRoutingRequest lanOnly = new WireGuardProviderRoutingRequest();
        lanOnly.setRoutingMode("LAN_ONLY");
        lanOnly.setCustomAllowedIps(List.of());
        assertThrows(WireGuardProviderConflictException.class, () -> service.updateRouting(1, lanOnly));
        assertEquals("ERROR", runtimeState().getState());
        assertTrue(runtimeState().isGuardActive());
        assertEquals(List.of("dev1"), runtimeState().getDeviceIds());

        // Routing edit while ERROR-with-route updates guard CIDRs/mode without restarting/up.
        Mockito.clearInvocations(controlService, networkStateMachine);
        WireGuardProviderRoutingRequest custom = new WireGuardProviderRoutingRequest();
        custom.setRoutingMode("CUSTOM");
        custom.setCustomAllowedIps(List.of("10.0.0.0/8"));
        service.updateRouting(1, custom);
        assertEquals("ERROR", runtimeState().getState());
        assertEquals(List.of("10.0.0.0/8"), runtimeState().getEffectiveIpv4Cidrs());
        assertEquals("CUSTOM", runtimeState().getRoutingMode());
        assertTrue(runtimeState().isGuardActive());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
        verify(networkStateMachine).updateFirewall();

        // Rename/edit in ERROR updates runtime name/guard inputs in place.
        String edit = "{\"name\":\"GuardEdited\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"routingMode\":\"CUSTOM\",\"customAllowedIps\":[\"10.0.0.0/8\"],"
                + "\"deviceIds\":[\"dev1\"],\"peers\":[{\"publicKey\":\"" + PEER_KEY
                + "\",\"endpoint\":\"vpn.example.com\",\"port\":51820,\"persistentKeepalive\":25}]}";
        service.updateProfile(1, edit.getBytes(StandardCharsets.UTF_8), false);
        assertEquals("GuardEdited", runtimeState().getActiveProfileName());
        assertEquals(List.of("10.0.0.0/8"), runtimeState().getEffectiveIpv4Cidrs());
        assertTrue(runtimeState().isGuardActive());
        assertEquals("GuardEdited", service.getStatus().getActiveProfileName());

        // Removing the last guarded device clears guardActive (no empty guard chain reported active).
        Mockito.clearInvocations(squidConfigController, networkStateMachine);
        service.setDevices(1, List.of(), false);
        assertTrue(runtimeState().getDeviceIds().isEmpty());
        assertFalse(runtimeState().isGuardActive());
        assertEquals(List.of(), service.getStatus().getAssignedDeviceIds());
        verify(squidConfigController).updateWireGuardProviderDevicesAcl(eq(1), any());
        verify(networkStateMachine).updateFirewall();

        // Adding a device back restores guardActive in ERROR.
        service.setDevices(1, List.of("dev1"), false);
        assertEquals(List.of("dev1"), runtimeState().getDeviceIds());
        assertTrue(runtimeState().isGuardActive());

        // Force-moving the device from ERROR-guarded source profile A to inactive B
        // must refresh A's runtime/guard inputs, Squid ACL and firewall.
        Mockito.clearInvocations(squidConfigController, networkStateMachine);
        service.setDevices(2, List.of("dev1"), true);
        assertTrue(storedProfile(1).getDeviceIds().isEmpty());
        assertEquals(Set.of("dev1"), storedProfile(2).getDeviceIds());
        assertTrue(runtimeState().getDeviceIds().isEmpty());
        assertFalse(runtimeState().isGuardActive());
        assertEquals("ERROR", runtimeState().getState());
        ArgumentCaptor<Set<Device>> devicesCaptor = ArgumentCaptor.forClass(Set.class);
        verify(squidConfigController).updateWireGuardProviderDevicesAcl(eq(1), devicesCaptor.capture());
        assertTrue(devicesCaptor.getValue().isEmpty());
        verify(squidConfigController).updateSquidConfig();
        verify(networkStateMachine).updateFirewall();
    }

    @Test
    void failedSyncAfterRenameRevertsDbAndRuntimeName() {
        storeProfile(profile(1));
        service.enableProfile(1);
        Mockito.doThrow(new IllegalStateException("sync failed")).when(controlService).syncConf(any());
        String renameAndPeer = "{\"name\":\"NewName\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"routingMode\":\"FULL_TUNNEL\",\"deviceIds\":[\"dev1\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY
                + "\",\"endpoint\":\"vpn2.example.com\",\"port\":51821,\"persistentKeepalive\":25}]}";
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.updateProfile(1, renameAndPeer.getBytes(StandardCharsets.UTF_8), false));
        assertEquals("handshake_failed", exception.getResponse().getError());
        assertEquals("sync_failed", exception.getResponse().getReason());
        assertEquals("Work", storedProfile(1).getName());
        assertEquals("Work", runtimeState().getActiveProfileName());
        assertEquals("Work", service.getStatus().getActiveProfileName());
        assertEquals("CONNECTED", runtimeState().getState());
    }

    @Test
    void enableRejectsIpv4OnlyProfileWithIpv6CustomDefaultRoute() {
        WireGuardProviderProfile profile = profile(1);
        profile.setRoutingMode(WireGuardProviderRoutingMode.CUSTOM);
        profile.setCustomAllowedIps(List.of("::/0"));
        storeProfile(profile);
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(1));
        assertEquals("profile_invalid", exception.getResponse().getError());
        assertEquals("ipv6_runtime_deferred", exception.getResponse().getReason());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
        assertFalse(storedProfile(1).isEnabled());
    }

    @Test
    void renamingActiveProfileUpdatesRuntimeStatusName() {
        storeProfile(profile(1));
        service.enableProfile(1);
        Mockito.clearInvocations(controlService);
        String rename = "{\"name\":\"Renamed\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"routingMode\":\"FULL_TUNNEL\",\"deviceIds\":[\"dev1\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY
                + "\",\"endpoint\":\"vpn.example.com\",\"port\":51820,\"persistentKeepalive\":25}]}";
        WireGuardProviderProfileView view = (WireGuardProviderProfileView) service.updateProfile(
                1, rename.getBytes(StandardCharsets.UTF_8), false);
        assertEquals("Renamed", view.getName());
        assertEquals("Renamed", runtimeState().getActiveProfileName());
        assertEquals("Renamed", service.getStatus().getActiveProfileName());
        assertEquals("CONNECTED", runtimeState().getState());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
        verify(controlService, never()).syncConf(any());
    }

    @Test
    void deleteActiveProfileStopsFirstThenDeletes() {
        storeProfile(profile(1));
        service.enableProfile(1);
        assertTrue(service.deleteProfile(1));
        verify(controlService).down();
        verify(dataSource).delete(WireGuardProviderProfile.class, 1);
        assertNull(dataSource.get(WireGuardProviderProfile.class, 1));
        assertEquals("DISABLED", runtimeState().getState());
        assertThrows(NotFoundException.class, () -> service.enableProfile(1));
    }

    @Test
    void resetWipesProfilesRuntimeRoutesSquidAndFirewall() {
        storeProfile(profile(1));
        service.enableProfile(1);
        WireGuardProviderStatusView status = service.reset();
        assertEquals("DISABLED", status.getState());
        verify(controlService).delete();
        verify(routingController).releaseAllWireGuardProviderRoutes();
        verify(squidConfigController).removeOrphanWireGuardProviderAcls(Set.of());
        verify(dataSource).deleteAll(WireGuardProviderProfile.class);
        verify(dataSource).setIdSequence(WireGuardProviderProfile.class, 0);
        assertTrue(stores.getOrDefault(WireGuardProviderProfile.class, Map.of()).isEmpty());
        assertEquals("DISABLED", runtimeState().getState());
        verify(networkStateMachine, atLeast(3)).updateFirewall();
    }

    private static org.mockito.verification.VerificationMode atLeast(int n) {
        return Mockito.atLeast(n);
    }

    @Test
    void developerTeardownListenerWipesAllProviderState() {
        storeProfile(profile(1));
        service.enableProfile(1);
        ArgumentCaptor<Runnable> listener = ArgumentCaptor.forClass(Runnable.class);
        verify(developerModeService).addTeardownListener(listener.capture());
        listener.getValue().run();
        verify(controlService).delete();
        verify(routingController).releaseAllWireGuardProviderRoutes();
        verify(dataSource).deleteAll(WireGuardProviderProfile.class);
        assertEquals("DISABLED", runtimeState().getState());
    }

    @Test
    void initWithoutDeveloperModeWipesProfilesAndStaleRuntime() {
        storeProfile(profile(1));
        when(developerModeService.isActive()).thenReturn(false);
        service.init();
        verify(controlService).delete();
        verify(routingController).releaseAllWireGuardProviderRoutes();
        verify(dataSource).deleteAll(WireGuardProviderProfile.class);
        verify(dataSource).setIdSequence(WireGuardProviderProfile.class, 0);
        verify(squidConfigController).removeOrphanWireGuardProviderAcls(Set.of());
        assertEquals("DISABLED", runtimeState().getState());
    }

    @Test
    void initWithoutEnabledProfileCleansStaleRuntimeAndKeepsProfiles() {
        WireGuardProviderProfile profile = profile(1);
        profile.setEnabled(false);
        storeProfile(profile);
        service.init();
        verify(controlService).delete();
        verify(routingController).releaseAllWireGuardProviderRoutes();
        verify(squidConfigController).removeOrphanWireGuardProviderAcls(Set.of(1));
        verify(dataSource, never()).deleteAll(WireGuardProviderProfile.class);
        assertEquals("DISABLED", runtimeState().getState());
    }

    @Test
    void initRestoresEnabledProfileWhenDeveloperActiveAndServerAus() {
        WireGuardProviderProfile profile = profile(1);
        profile.setEnabled(true);
        storeProfile(profile);
        org.mockito.InOrder order = Mockito.inOrder(routingController);
        service.init();
        order.verify(routingController).cleanupStaleWireGuardProviderRoutes(List.of());
        order.verify(routingController).createWireGuardProviderRoute();
        verify(controlService).up(eq(profile), eq(7), eq(1420));
        assertEquals("CONNECTED", runtimeState().getState());
        assertEquals("CONNECTED", service.getStatus().getState());
    }

    @Test
    void initFailsClosedWhenServerExperimentActive() {
        WireGuardProviderProfile profile = profile(1);
        profile.setEnabled(true);
        storeProfile(profile);
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.FULL);
        service.init();
        assertFalse(profile.isEnabled());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
        assertEquals("ERROR", runtimeState().getState());
        assertEquals("wireguard_server_active", runtimeState().getLastError());
    }

    @Test
    void devicesConflictWithTorRequiresForceAndReassigns() {
        Device torDevice = new Device();
        torDevice.setId("tor1");
        torDevice.setName("TorPhone");
        torDevice.setUseAnonymizationService(true);
        torDevice.setRouteThroughTor(true);
        devices.add(torDevice);
        Device vpnDevice = new Device();
        vpnDevice.setId("vpn1");
        vpnDevice.setName("VpnLaptop");
        vpnDevice.setUseAnonymizationService(true);
        vpnDevice.setUseVPNProfileID(4);
        devices.add(vpnDevice);
        storeProfile(profile(1));

        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.setDevices(1, List.of("tor1", "vpn1"), false));
        assertEquals(409, exception.getHttpStatus());
        assertEquals("device_conflict", exception.getResponse().getError());
        assertEquals(2, exception.getResponse().getConflicts().size());
        assertEquals(WireGuardProviderDeviceConflict.TOR, exception.getResponse().getConflicts().get(0).getReason());
        assertEquals(WireGuardProviderDeviceConflict.VPN_CONNECT,
                exception.getResponse().getConflicts().get(1).getReason());
        verify(anonymousService, never()).disableTor(any());
        verify(anonymousService, never()).disableVpn(any());

        WireGuardProviderProfileView view = (WireGuardProviderProfileView) service.setDevices(
                1, List.of("tor1", "vpn1"), true);
        assertEquals(Set.of("tor1", "vpn1"), view.getDeviceIds());
        verify(anonymousService).disableTor(torDevice);
        verify(anonymousService).disableVpn(vpnDevice);

        WireGuardProviderValidationException unknown = assertThrows(WireGuardProviderValidationException.class,
                () -> service.setDevices(1, List.of("ghost"), true));
        assertEquals("unknown_device", unknown.getErrors().get(0).getCode());
    }

    @Test
    void activeDeviceChangeRefreshesSquidAndFirewallAndTorAssignmentRemovesProviderDevice() {
        storeProfile(profile(1));
        service.enableProfile(1);
        service.setDevices(1, List.of("dev1"), false);
        Mockito.clearInvocations(squidConfigController, networkStateMachine);
        Device device = devices.get(0);
        device.setUseAnonymizationService(true);
        device.setRouteThroughTor(true);
        assertTrue(service.removeDeviceFromAllProfiles("dev1"));
        assertTrue(storedProfile(1).getDeviceIds().isEmpty());
        assertTrue(runtimeState().getDeviceIds().isEmpty());
        verify(squidConfigController).updateWireGuardProviderDevicesAcl(eq(1), any());
        verify(squidConfigController).updateSquidConfig();
        verify(networkStateMachine).updateFirewall();
    }

    @Test
    void updateActiveProfilePeerChangeUsesSyncconfAndRoutingChangeRestartsWithGuard() {
        storeProfile(profile(1));
        service.enableProfile(1);
        Mockito.clearInvocations(controlService, routingController, networkStateMachine);

        String peerUpdate = "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY_2 + "\",\"endpoint\":\"vpn.example.com\",\"port\":51821}]}";
        service.updateProfile(1, peerUpdate.getBytes(StandardCharsets.UTF_8), false);
        verify(controlService).syncConf(any());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
        assertEquals(PEER_KEY_2, storedProfile(1).getPeers().get(0).getPublicKey());
        assertEquals(51821, storedProfile(1).getPeers().get(0).getPort());

        Mockito.clearInvocations(controlService, routingController, networkStateMachine);
        WireGuardProviderRoutingRequest routing = new WireGuardProviderRoutingRequest();
        routing.setRoutingMode("CUSTOM");
        routing.setCustomAllowedIps(List.of("10.0.0.0/8", "192.168.0.0/16"));
        service.updateRouting(1, routing);
        verify(controlService).up(eq(storedProfile(1)), eq(7), eq(1420));
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"),
                eq(List.of("10.0.0.0/8", "192.168.0.0/16")));
        verify(networkStateMachine, atLeast(2)).updateFirewall();
        assertEquals("CONNECTED", runtimeState().getState());
        assertEquals("CUSTOM", storedProfile(1).getRoutingMode().name());
    }

    @Test
    void restartFailureRestoresPreviousProfile() {
        storeProfile(profile(1));
        service.enableProfile(1);
        Mockito.clearInvocations(controlService);

        // First up call fails, restore up call succeeds.
        AtomicBoolean first = new AtomicBoolean(true);
        Mockito.doAnswer(inv -> {
            if (first.getAndSet(false)) {
                throw new IllegalStateException("first up failed");
            }
            return null;
        }).when(controlService).up(any(), anyInt(), anyInt());

        WireGuardProviderRoutingRequest routing = new WireGuardProviderRoutingRequest();
        routing.setRoutingMode("LAN_ONLY");
        routing.setCustomAllowedIps(List.of());
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.updateRouting(1, routing));
        assertEquals(409, exception.getHttpStatus());
        assertEquals("handshake_failed", exception.getResponse().getError());
        assertEquals("profile_restart_failed", exception.getResponse().getReason());
        assertEquals(WireGuardProviderRoutingMode.FULL_TUNNEL, storedProfile(1).getRoutingMode());
        assertEquals("CONNECTED", runtimeState().getState());
        verify(controlService, times(2)).up(any(), anyInt(), anyInt());
    }

    @Test
    void generateKeypairRequiresConfirmationAndRotatesOnConfirm() {
        storeProfile(profile(1));
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.generateKeypair(1, false));
        assertEquals(409, exception.getHttpStatus());
        assertEquals("confirmation_required", exception.getResponse().getError());

        when(controlService.deriveOrGenerateKeypair(null))
                .thenReturn(new WireGuardProviderControlService.Keypair(ROTATED_PRIVATE_KEY, ROTATED_PUBLIC_KEY));
        WireGuardProviderKeypairResponse response = service.generateKeypair(1, true);
        assertEquals(ROTATED_PUBLIC_KEY, response.getPublicKey());
        assertEquals(ROTATED_PRIVATE_KEY, storedProfile(1).getPrivateKey());
        assertEquals(ROTATED_PUBLIC_KEY, storedProfile(1).getPublicKey());
    }

    @Test
    void createUpdateMaskingAndImportPreviewNeverExposeSecrets() throws Exception {
        String createJson = json("\"privateKey\":\"" + PRIVATE_KEY + "\"");
        WireGuardProviderProfileView created = (WireGuardProviderProfileView) service.createProfile(
                createJson.getBytes(StandardCharsets.UTF_8), false);
        assertEquals(1, created.getId());
        assertTrue(created.isHasPrivateKey());
        assertFalse(created.isHasPresharedKey());
        assertEquals(PUBLIC_KEY, created.getPublicKey());
        ObjectMapper mapper = new ObjectMapper();
        String serialized = mapper.writeValueAsString(created);
        assertFalse(serialized.contains(PRIVATE_KEY));
        assertFalse(serialized.contains("\"privateKey\""));
        assertTrue(serialized.contains(PUBLIC_KEY));

        // Update via mask keeps existing secrets.
        String updateJson = "{\"name\":\"Work 2\",\"privateKey\":\"************\","
                + "\"addresses\":[\"10.99.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY + "\",\"presharedKey\":\"" + PSK
                + "\",\"endpoint\":\"vpn.example.com\",\"port\":51820}]}";
        WireGuardProviderProfileView updated = (WireGuardProviderProfileView) service.updateProfile(
                1, updateJson.getBytes(StandardCharsets.UTF_8), false);
        assertEquals("Work 2", updated.getName());
        assertTrue(updated.isHasPresharedKey());
        assertEquals(PRIVATE_KEY, storedProfile(1).getPrivateKey());
        assertEquals(PSK, storedProfile(1).getPeers().get(0).getPresharedKey());

        String clearJson = "{\"name\":\"Work 2\",\"clearPresharedKey\":true,"
                + "\"addresses\":[\"10.99.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY + "\",\"endpoint\":\"vpn.example.com\",\"port\":51820}]}";
        WireGuardProviderProfileView cleared = (WireGuardProviderProfileView) service.updateProfile(
                1, clearJson.getBytes(StandardCharsets.UTF_8), false);
        assertFalse(cleared.isHasPresharedKey());
        assertNull(storedProfile(1).getPeers().get(0).getPresharedKey());
        assertEquals(PRIVATE_KEY, storedProfile(1).getPrivateKey());

        String conf = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nPresharedKey = " + PSK
                + "\nEndpoint = vpn.example.com:51820\nAllowedIPs = 0.0.0.0/0\n";
        WireGuardProviderImportResult preview = service.importConf(
                conf.getBytes(StandardCharsets.UTF_8), "Imported", false);
        assertTrue(preview.isValid());
        assertFalse(preview.isCommitted());
        assertNotNull(preview.getPreview());
        assertNull(preview.getProfile());
        String previewJson = mapper.writeValueAsString(preview);
        assertFalse(previewJson.contains(PRIVATE_KEY));
        assertFalse(previewJson.contains(PSK));
        assertTrue(preview.getPreview().isHasPrivateKey());
        assertTrue(preview.getPreview().isHasPresharedKey());

        WireGuardProviderImportResult committed = service.importConf(
                conf.getBytes(StandardCharsets.UTF_8), "Imported", true);
        assertTrue(committed.isValid());
        assertTrue(committed.isCommitted());
        assertEquals(2, committed.getProfile().getId());
        assertEquals(PUBLIC_KEY, committed.getProfile().getPublicKey());

        WireGuardProviderImportResult invalid = service.importConf(
                ("[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                        + "PostUp = echo hi\n").getBytes(StandardCharsets.UTF_8), null, false);
        assertFalse(invalid.isValid());
        assertTrue(invalid.getErrors().stream().anyMatch(e -> "unsupported_key".equals(e.getCode())));
    }

    @Test
    void clientConfigAndQrExportContainSecretsButStatusAndViewsNeverDo() throws Exception {
        WireGuardProviderProfile profile = profile(1);
        profile.getPeers().get(0).setPresharedKey(PSK);
        storeProfile(profile);
        service.enableProfile(1);
        WireGuardProviderClientConfigView config = service.getClientConfig(1);
        assertTrue(config.getConfiguration().contains("PrivateKey = " + PRIVATE_KEY));
        assertTrue(config.getConfiguration().contains("PresharedKey = " + PSK));
        assertTrue(config.getConfiguration().contains("AllowedIPs = 0.0.0.0/0"));
        byte[] png = service.renderQrPng(1);
        assertTrue(png.length > 100);
        assertEquals((byte) 0x89, png[0]);
        assertEquals((byte) 'P', png[1]);

        WireGuardProviderStatusView status = service.getStatus();
        WireGuardProviderProfileView view = service.getProfileView(1);
        ObjectMapper mapper = new ObjectMapper();
        String statusJson = mapper.writeValueAsString(status);
        String viewJson = mapper.writeValueAsString(view);
        for (String json : List.of(statusJson, viewJson)) {
            assertFalse(json.contains(PRIVATE_KEY));
            assertFalse(json.contains(PSK));
        }
        assertFalse(viewJson.contains("\"privateKey\""));
        assertFalse(viewJson.contains("\"presharedKey\""));
        assertTrue(viewJson.contains("\"hasPrivateKey\":true"));
        assertTrue(viewJson.contains("\"hasPresharedKey\":true"));
        assertTrue(viewJson.contains(PUBLIC_KEY));
        assertTrue(viewJson.contains(PEER_KEY));
    }

    @Test
    void preflightReportsChecksAndTruthfulDeferredWarnings() {
        storeProfile(profile(1));
        when(dataSource.getOpenVpnServerState()).thenReturn(true);
        WireGuardProviderPreflightReport report = service.getPreflight(1);
        assertFalse(report.isBlocked());
        assertTrue(report.isPassed());
        assertTrue(report.isRequiresConfirmation());
        assertEquals(1, report.getProfileId());
        Map<String, String> statuses = new HashMap<>();
        for (WireGuardPreflightCheck check : report.getChecks()) {
            statuses.put(check.getId(), check.getStatus());
            assertTrue(check.getMessageKey().startsWith("adminconsole.developer.wireguard.provider.check."));
        }
        assertEquals("PASS", statuses.get("developer_mode"));
        assertEquals("PASS", statuses.get("server_mode_exclusion"));
        assertEquals("PASS", statuses.get("profile_validation"));
        assertEquals("PASS", statuses.get("endpoint_resolution"));
        assertEquals("PASS", statuses.get("wireguard_helper"));
        assertEquals("PASS", statuses.get("fwmark_available"));
        assertEquals("PASS", statuses.get("ipv4_runtime"));
        assertEquals("WARN", statuses.get("dns_runtime"));
        assertEquals("WARN", statuses.get("ipv6_readiness"));
        assertEquals("WARN", statuses.get("openvpn_mobile"));

        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.FULL);
        WireGuardProviderPreflightReport blocked = service.getPreflight(1);
        assertTrue(blocked.isBlocked());
        assertEquals("FAIL", blocked.getChecks().stream()
                .filter(c -> "server_mode_exclusion".equals(c.getId())).findFirst().orElseThrow().getStatus());

        WireGuardProviderPreflightReport missing = service.getPreflight(99);
        assertTrue(missing.isBlocked());
        assertTrue(missing.getChecks().stream()
                .anyMatch(c -> "profile_validation".equals(c.getId()) && "not_found".equals(c.getValue())));
    }

    @Test
    void preflightFailsOnUnresolvableEndpointAndStaleWg1Warns() {
        storeProfile(profile(1));
        when(systemProbe.resolveHost(anyString())).thenReturn(List.of());
        assertTrue(service.getPreflight(1).isBlocked());

        when(systemProbe.resolveHost(anyString())).thenReturn(List.of("203.0.113.10"));
        WireGuardProviderRuntimeStatus stale = helperStatus(0L, 0L, 0L);
        helperStatus.set(stale);
        WireGuardProviderPreflightReport report = service.getPreflight(1);
        assertTrue(report.getChecks().stream()
                .anyMatch(c -> "stale_wg1".equals(c.getId()) && "WARN".equals(c.getStatus())));
    }

    @Test
    void inactiveDeveloperModeIsForbiddenEverywhere() {
        storeProfile(profile(1));
        when(developerModeService.isActive()).thenReturn(false);
        assertThrows(ForbiddenException.class, () -> service.listProfiles());
        assertThrows(ForbiddenException.class, () -> service.enableProfile(1));
        assertThrows(ForbiddenException.class, () -> service.reset());
        assertThrows(ForbiddenException.class, () -> service.getPreflight(null));
        assertThrows(ForbiddenException.class, () -> service.getProfileView(1));
    }

    private WireGuardProviderProfile storedProfile(int id) {
        return (WireGuardProviderProfile) stores.getOrDefault(WireGuardProviderProfile.class, Map.of()).get(id);
    }
}
