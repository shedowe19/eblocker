package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.http.backup.WireGuardProviderBackup;
import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeStatus;
import org.eblocker.server.common.data.wireguard.WireGuardProviderState;
import org.eblocker.server.common.data.wireguard.WireGuardProviderTelemetry;
import org.eblocker.server.common.TestClock;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.WireGuardProviderSystemProbe;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.service.FeatureToggleRouter;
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
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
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
    private EblockerDnsServer eblockerDnsServer;
    private FeatureToggleRouter featureToggleRouter;
    private TestClock clock;
    private FakeScheduler scheduler;
    private WireGuardProviderService service;

    private static final class FakeScheduler implements WireGuardProviderScheduler {
        private final Deque<ScheduledTask> tasks = new ArrayDeque<>();

        private static final class ScheduledTask {
            final Runnable runnable;
            final long delayMillis;
            boolean cancelled;

            ScheduledTask(Runnable runnable, long delayMillis) {
                this.runnable = runnable;
                this.delayMillis = delayMillis;
            }
        }

        @Override
        public Cancellable schedule(Runnable task, long delayMillis) {
            ScheduledTask scheduled = new ScheduledTask(task, delayMillis);
            tasks.addLast(scheduled);
            return () -> scheduled.cancelled = true;
        }

        ScheduledTask next() {
            while (!tasks.isEmpty()) {
                ScheduledTask task = tasks.pollFirst();
                if (!task.cancelled) {
                    return task;
                }
            }
            return null;
        }

        boolean runNext() {
            ScheduledTask task = next();
            if (task == null) {
                return false;
            }
            task.runnable.run();
            return true;
        }

        long nextDelay() {
            ScheduledTask task = peek();
            return task == null ? -1L : task.delayMillis;
        }

        private ScheduledTask peek() {
            for (ScheduledTask task : tasks) {
                if (!task.cancelled) {
                    return task;
                }
            }
            return null;
        }

        void clear() {
            tasks.clear();
        }
    }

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
        Mockito.when(dataSource.getIdSequence(any(Class.class)))
                .thenAnswer(inv -> sequences.getOrDefault(inv.getArgument(0), 0));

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
        eblockerDnsServer = Mockito.mock(EblockerDnsServer.class);
        when(eblockerDnsServer.isEnabled()).thenReturn(true);
        when(eblockerDnsServer.addWireGuardProviderResolver(anyInt(), any(), any(), any())).thenReturn(true);
        featureToggleRouter = Mockito.mock(FeatureToggleRouter.class);
        when(featureToggleRouter.isIp6Enabled()).thenReturn(false);
        clock = new TestClock(Instant.ofEpochSecond(1_700_000_000L), ZoneOffset.UTC);
        scheduler = new FakeScheduler();

        service = new WireGuardProviderService(dataSource, developerModeService, serverService,
                controlService, validator, confParser, routingController, squidConfigController,
                networkStateMachine, deviceService, anonymousService, systemProbe,
                eblockerDnsServer, featureToggleRouter, clock, scheduler, 60L, 10L, 180L, 5000L);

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
        profile.setAcceptDnsLeak(true);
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
        List<Boolean> firewallGuardStates = new ArrayList<>();
        Mockito.doAnswer(inv -> {
            WireGuardProviderRuntimeState current = runtimeState();
            firewallGuardStates.add(current != null && current.isGuardActive());
            return null;
        }).when(networkStateMachine).updateFirewall();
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
        assertEquals("3b", status.getCapabilities().getPhase());
        assertTrue(status.getCapabilities().isIpv4Tunnel());
        assertTrue(status.getCapabilities().isIpv6Tunnel());
        assertTrue(status.getCapabilities().isDnsResolver());
        assertTrue(status.getCapabilities().isDnsLeakValidation());
        assertTrue(status.getCapabilities().isKillSwitchPolicy());
        assertTrue(status.getCapabilities().isDegradedRetry());
        assertTrue(status.getCapabilities().isProfileSwitching());
        assertTrue(status.getCapabilities().getDeferred().isEmpty());
        assertTrue(status.isKillSwitchConfigured());
        assertFalse(status.isKillSwitchActive());
        assertFalse(status.isDnsResolverAttached());
        assertFalse(status.isIpv6Blocked());
        assertTrue(profile.isEnabled());

        verify(controlService).up(eq(profile), eq(7), eq(1420));
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"), eq(List.of("0.0.0.0/0")));
        verify(squidConfigController).updateWireGuardProviderDevicesAcl(eq(1), any());
        verify(squidConfigController).updateSquidConfig();
        verify(networkStateMachine, times(2)).updateFirewall();
        assertEquals(List.of(true, false), firewallGuardStates,
                "killSwitch=true enable must guard in STARTING and remove the guard in CONNECTED");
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
    void enableDualStackProfileAppliesIpv6RoutesFirewallAndStatus() {
        when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        when(systemProbe.isIpv6ForwardingEnabled()).thenReturn(true);
        when(systemProbe.isIp6TablesNatAvailable()).thenReturn(true);
        WireGuardProviderProfile profile = profile(1);
        profile.setAddresses(List.of("10.99.0.2/32", "fd00::2/128"));
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        WireGuardProviderStatusView status = service.enableProfile(1);
        assertEquals("CONNECTED", status.getState());
        assertFalse(status.isIpv6Blocked());
        assertEquals(List.of("10.99.0.2/32", "fd00::2/128"), status.getAddresses());
        verify(controlService).up(eq(profile), eq(7), eq(1280));
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"),
                eq(List.of("0.0.0.0/0", "::/0")));
        verify(eblockerDnsServer).addWireGuardProviderResolver(eq(1), eq(List.of("10.99.0.53")),
                eq("10.99.0.2"), eq("fd00::2"));
        verify(eblockerDnsServer).useWireGuardProviderResolver(eq(devices.get(0)), eq(1));
        assertTrue(status.isDnsResolverAttached());
        assertTrue(runtimeState().isDnsResolverAttached());
        assertEquals(List.of("fd00::2"), runtimeState().getTunnelIpv6Addresses());
        assertEquals(List.of("0.0.0.0/0", "::/0"), WireGuardProviderValidator.effectiveAllowedIps(profile));
    }

    @Test
    void enableIpv6ProfileRejectedWhenIpv6PrerequisitesMissing() {
        WireGuardProviderProfile profile = profile(1);
        profile.setAddresses(List.of("10.99.0.2/32", "fd00::2/128"));
        storeProfile(profile);
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(1));
        assertEquals(409, exception.getHttpStatus());
        assertEquals("profile_invalid", exception.getResponse().getError());
        assertTrue(exception.getResponse().getReason().startsWith("ipv6_feature:")
                || exception.getResponse().getReason().contains("ipv6_"), exception.getResponse().getReason());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
    }

    @Test
    void enableIpv4OnlyFullTunnelOnIpv6NetworkBlocksIpv6AndReportsFlag() {
        when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        WireGuardProviderProfile profile = profile(1);
        storeProfile(profile);
        WireGuardProviderStatusView status = service.enableProfile(1);
        assertEquals("CONNECTED", status.getState());
        assertTrue(status.isIpv6Blocked());
        assertTrue(runtimeState().isIpv6Blocked());
        assertEquals(List.of("dev1"), runtimeState().getIpv6BlockedDeviceIds());
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"), eq(List.of("0.0.0.0/0")));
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
        assertTrue(runtime.isMarksActive());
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
    void errorStateEndpointEditRefreshesResolvedIpAndClearsStaleValueWhenResolutionFails() {
        WireGuardProviderProfile profile = profile(1);
        when(systemProbe.resolveHost("vpn.example.com")).thenReturn(List.of("203.0.113.10"));
        when(systemProbe.resolveHost("new.example.com")).thenReturn(List.of("203.0.113.20"));
        when(systemProbe.resolveHost("unresolved.example.com")).thenReturn(List.of());
        storeProfile(profile);
        service.enableProfile(1);
        Mockito.doThrow(new IllegalStateException("up failed")).when(controlService).up(any(), anyInt(), anyInt());
        WireGuardProviderRoutingRequest lanOnly = new WireGuardProviderRoutingRequest();
        lanOnly.setRoutingMode("LAN_ONLY");
        lanOnly.setCustomAllowedIps(List.of());
        assertThrows(WireGuardProviderConflictException.class, () -> service.updateRouting(1, lanOnly));
        assertEquals("ERROR", runtimeState().getState());
        assertEquals("vpn.example.com", service.getStatus().getEndpointHost());
        assertEquals("203.0.113.10", service.getStatus().getEndpointResolvedIp());
        Mockito.clearInvocations(controlService);

        String refreshed = "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"routingMode\":\"FULL_TUNNEL\",\"killSwitch\":true,\"acceptDnsLeak\":true,"
                + "\"dnsMode\":\"DEFAULT\",\"deviceIds\":[\"dev1\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY
                + "\",\"endpoint\":\"new.example.com\",\"port\":51821,\"persistentKeepalive\":25}]}";
        service.updateProfile(1, refreshed.getBytes(StandardCharsets.UTF_8), false);
        WireGuardProviderStatusView updated = service.getStatus();
        assertEquals("new.example.com", updated.getEndpointHost());
        assertEquals(51821, updated.getEndpointPort());
        assertEquals("203.0.113.20", updated.getEndpointResolvedIp());
        assertEquals("203.0.113.20", runtimeState().getEndpointResolvedIp());
        verify(controlService, never()).up(any(), anyInt(), anyInt());

        String unresolved = "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"routingMode\":\"FULL_TUNNEL\",\"killSwitch\":true,\"acceptDnsLeak\":true,"
                + "\"dnsMode\":\"DEFAULT\",\"deviceIds\":[\"dev1\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY
                + "\",\"endpoint\":\"unresolved.example.com\",\"port\":51822,\"persistentKeepalive\":25}]}";
        service.updateProfile(1, unresolved.getBytes(StandardCharsets.UTF_8), false);
        WireGuardProviderStatusView cleared = service.getStatus();
        assertEquals("unresolved.example.com", cleared.getEndpointHost());
        assertEquals(51822, cleared.getEndpointPort());
        assertNull(cleared.getEndpointResolvedIp());
        assertNull(runtimeState().getEndpointResolvedIp());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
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
        assertEquals("ipv6_address_required", exception.getResponse().getReason());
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
    void initRestoresEnabledProfileCleansPersistedRuntimeRouteBeforeAllocatingFreshRoute() {
        WireGuardProviderProfile profile = profile(1);
        profile.setEnabled(true);
        storeProfile(profile);
        WireGuardProviderRuntimeState persisted = new WireGuardProviderRuntimeState();
        persisted.setState(WireGuardProviderState.CONNECTED.name());
        persisted.setActiveProfileId(1);
        persisted.setRoute(5);
        singletons.put(WireGuardProviderRuntimeState.class, persisted);

        InOrder order = Mockito.inOrder(routingController);
        service.init();

        order.verify(routingController).cleanupStaleWireGuardProviderRoutes(List.of(5));
        order.verify(routingController).createWireGuardProviderRoute();
        verify(controlService).up(eq(profile), eq(7), eq(1420));
        assertEquals("CONNECTED", runtimeState().getState());
        assertEquals(7, runtimeState().getRoute());
    }

    @Test
    void statusServerModeReportsTransitioningWhileServerReservationIsHeld() {
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.AUS);
        when(serverService.isProviderActivationBlocked()).thenReturn(true);
        assertEquals("transitioning", service.getStatus().getServerMode());

        when(serverService.isProviderActivationBlocked()).thenReturn(false);
        assertEquals("AUS", service.getStatus().getServerMode());

        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.LITE);
        when(serverService.isProviderActivationBlocked()).thenReturn(true);
        assertEquals("LITE", service.getStatus().getServerMode());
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
        WireGuardProviderProfile initial = profile(1);
        initial.getPeers().get(0).setEndpoint("old.example.com");
        initial.getPeers().get(0).setPort(51820);
        when(systemProbe.resolveHost("old.example.com")).thenReturn(List.of("203.0.113.11"));
        when(systemProbe.resolveHost("new.example.com")).thenReturn(List.of("203.0.113.12"));
        storeProfile(initial);
        service.enableProfile(1);
        assertEquals("old.example.com", service.getStatus().getEndpointHost());
        assertEquals(51820, service.getStatus().getEndpointPort());
        assertEquals("203.0.113.11", service.getStatus().getEndpointResolvedIp());
        Mockito.clearInvocations(controlService, routingController, networkStateMachine, dataSource);

        String peerUpdate = "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY_2 + "\",\"endpoint\":\"new.example.com\",\"port\":51821}]}";
        service.updateProfile(1, peerUpdate.getBytes(StandardCharsets.UTF_8), false);
        verify(controlService).syncConf(any());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
        assertEquals(PEER_KEY_2, storedProfile(1).getPeers().get(0).getPublicKey());
        assertEquals(51821, storedProfile(1).getPeers().get(0).getPort());
        WireGuardProviderStatusView updated = service.getStatus();
        assertEquals("new.example.com", updated.getEndpointHost());
        assertEquals(51821, updated.getEndpointPort());
        assertEquals("203.0.113.12", updated.getEndpointResolvedIp());
        assertEquals("new.example.com", runtimeState().getEndpointHost());
        assertEquals(51821, runtimeState().getEndpointPort());
        assertEquals("203.0.113.12", runtimeState().getEndpointResolvedIp());
        verify(dataSource, Mockito.atLeastOnce()).save(any(WireGuardProviderRuntimeState.class));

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
        assertEquals("new.example.com", service.getStatus().getEndpointHost());
        assertEquals(51821, service.getStatus().getEndpointPort());
        assertEquals("203.0.113.12", service.getStatus().getEndpointResolvedIp());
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
    void preflightReportsChecksAndWarnings() {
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
        assertEquals("PASS", statuses.get("dns_runtime"));
        assertEquals("PASS", statuses.get("dns_leak_risk"));
        assertEquals("PASS", statuses.get("ipv6_feature"));
        assertEquals("PASS", statuses.get("ipv6_forwarding"));
        assertEquals("PASS", statuses.get("ipv6_nat66"));
        assertEquals("PASS", statuses.get("ipv6_dns"));
        assertEquals("PASS", statuses.get("ipv6_readiness"));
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

    @Test
    void preflightDnsLeakHardFailsFullTunnelDefaultWithKillSwitchUnlessAccepted() {
        WireGuardProviderProfile profile = profile(1);
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        WireGuardProviderPreflightReport report = service.getPreflight(1);
        assertTrue(report.isBlocked());
        WireGuardPreflightCheck leak = report.getChecks().stream()
                .filter(c -> "dns_leak_risk".equals(c.getId())).findFirst().orElseThrow();
        assertEquals("FAIL", leak.getStatus());
        assertEquals("dns_leak_requires_profile_or_accept", leak.getValue());
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(1));
        assertEquals("profile_invalid", exception.getResponse().getError());
        assertTrue(exception.getResponse().getReason().startsWith("dns_leak_risk:"),
                exception.getResponse().getReason());
        verify(controlService, never()).up(any(), anyInt(), anyInt());

        // Explicit acceptDnsLeak=true satisfies the preflight (no hard fail).
        profile.setAcceptDnsLeak(true);
        storeProfile(profile);
        assertFalse(service.getPreflight(1).isBlocked());
        assertEquals("PASS", service.getPreflight(1).getChecks().stream()
                .filter(c -> "dns_leak_risk".equals(c.getId())).findFirst().orElseThrow().getStatus());

        // Without kill switch, FULL_TUNNEL + DEFAULT is a warning, not a hard fail.
        profile.setAcceptDnsLeak(false);
        profile.setKillSwitch(false);
        storeProfile(profile);
        WireGuardProviderPreflightReport warning = service.getPreflight(1);
        assertFalse(warning.isBlocked());
        WireGuardPreflightCheck warnCheck = warning.getChecks().stream()
                .filter(c -> "dns_leak_risk".equals(c.getId())).findFirst().orElseThrow();
        assertEquals("WARN", warnCheck.getStatus());
        assertEquals("dns_leak_warning", warnCheck.getValue());
    }

    @Test
    void preflightCustomDnsServerOutsideTunnelCidrsWarnsNotRouted() {
        WireGuardProviderProfile profile = profile(1);
        profile.setRoutingMode(WireGuardProviderRoutingMode.CUSTOM);
        profile.setCustomAllowedIps(List.of("10.0.0.0/8"));
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("8.8.8.8"));
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        WireGuardProviderPreflightReport report = service.getPreflight(1);
        assertFalse(report.isBlocked());
        WireGuardPreflightCheck leak = report.getChecks().stream()
                .filter(c -> "dns_leak_risk".equals(c.getId())).findFirst().orElseThrow();
        assertEquals("WARN", leak.getStatus());
        assertEquals("dns_server_not_routed", leak.getValue());

        profile.setDnsServers(List.of("10.1.2.53"));
        storeProfile(profile);
        WireGuardPreflightCheck routed = service.getPreflight(1).getChecks().stream()
                .filter(c -> "dns_leak_risk".equals(c.getId())).findFirst().orElseThrow();
        assertEquals("PASS", routed.getStatus());
        assertEquals("dns_servers_routed", routed.getValue());
    }

    @Test
    void dnsProfileAttachesResolverOnEnableAndRestoresDefaultOnDisable() {
        WireGuardProviderProfile profile = profile(1);
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        WireGuardProviderStatusView status = service.enableProfile(1);
        assertTrue(status.isDnsResolverAttached());
        verify(eblockerDnsServer).addWireGuardProviderResolver(eq(1), eq(List.of("10.99.0.53")),
                eq("10.99.0.2"), eq(null));
        verify(eblockerDnsServer).useWireGuardProviderResolver(eq(devices.get(0)), eq(1));
        assertTrue(runtimeState().isDnsResolverAttached());

        WireGuardProviderStatusView disabled = service.disableProfile(1);
        assertFalse(disabled.isDnsResolverAttached());
        verify(eblockerDnsServer).useDefaultResolver(eq(devices.get(0)));
        verify(eblockerDnsServer).removeWireGuardProviderResolver(1);
        assertFalse(runtimeState().isDnsResolverAttached());
    }

    @Test
    void dnsProfileRejectedWhenEblockerDnsDisabled() {
        when(eblockerDnsServer.isEnabled()).thenReturn(false);
        WireGuardProviderProfile profile = profile(1);
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        WireGuardProviderPreflightReport report = service.getPreflight(1);
        assertTrue(report.isBlocked());
        WireGuardPreflightCheck dns = report.getChecks().stream()
                .filter(c -> "dns_runtime".equals(c.getId())).findFirst().orElseThrow();
        assertEquals("FAIL", dns.getStatus());
        assertEquals("dns_disabled", dns.getValue());
    }

    @Test
    void degradedHandshakeStaleKeepsKillSwitchGuardResolverAndRetriesWithBackoffThenRecovers() {
        WireGuardProviderProfile profile = profile(1);
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setKillSwitch(true);
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        service.enableProfile(1);
        assertEquals("CONNECTED", runtimeState().getState());
        assertEquals(5000L, scheduler.nextDelay());
        Mockito.clearInvocations(controlService);

        // Advance beyond the 180 s handshake threshold without a new handshake.
        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 181L));
        assertTrue(scheduler.runNext());
        WireGuardProviderStatusView degraded = service.getStatus();
        assertEquals("DEGRADED", degraded.getState());
        assertEquals("handshake_stale", degraded.getLastError());
        assertTrue(degraded.isGuardActive());
        assertTrue(degraded.isKillSwitchActive());
        assertTrue(degraded.isKillSwitchConfigured());
        assertTrue(degraded.isEnabled());
        assertTrue(degraded.isDnsResolverAttached());
        assertEquals(0, degraded.getRetryAttempt());
        assertEquals(5, degraded.getRetryInSeconds());
        assertTrue(runtimeState().isMarksActive());
        verify(eblockerDnsServer, never()).useDefaultResolver(any());
        verify(controlService, never()).up(any(), anyInt(), anyInt());

        // Retry backoff: 5s, 10s, 20s, 40s, 60s, 60s.
        long[] expectedDelays = {10000L, 20000L, 40000L, 60000L, 60000L};
        for (int i = 0; i < expectedDelays.length; i++) {
            assertTrue(scheduler.runNext());
            assertEquals(expectedDelays[i], scheduler.nextDelay());
            assertEquals(i + 1, runtimeState().getRetryAttempt());
            assertEquals("DEGRADED", runtimeState().getState());
        }

        // Fresh handshake restores CONNECTED, removes guard and re-adds DNS/routes.
        helperStatus.set(helperStatus(1_700_000_000L + 181L, 1234L, 5678L));
        Mockito.clearInvocations(routingController, eblockerDnsServer);
        assertTrue(scheduler.runNext());
        assertEquals("CONNECTED", runtimeState().getState());
        WireGuardProviderStatusView recovered = service.getStatus();
        assertFalse(recovered.isGuardActive());
        assertTrue(runtimeState().isMarksActive());
        assertTrue(recovered.isDnsResolverAttached());
        assertNull(recovered.getLastError());
        assertEquals(0, recovered.getRetryAttempt());
        assertNull(recovered.getRetryInSeconds());
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"),
                eq(List.of("0.0.0.0/0")));
        verify(eblockerDnsServer).addWireGuardProviderResolver(eq(1), eq(List.of("10.99.0.53")),
                eq("10.99.0.2"), eq(null));
    }

    @Test
    void degradedInterfaceMissingWithKillSwitchTrueFailsClosedAndExplicitDisableCleansAll() {
        WireGuardProviderProfile profile = profile(1);
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setKillSwitch(true);
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        service.enableProfile(1);
        WireGuardProviderRuntimeStatus down = helperStatus(1_700_000_000L, 1L, 1L);
        down.setWg("down");
        helperStatus.set(down);
        assertTrue(scheduler.runNext());
        assertEquals("DEGRADED", runtimeState().getState());
        assertEquals("interface_missing", runtimeState().getLastError());
        assertTrue(runtimeState().isGuardActive());
        assertTrue(runtimeState().isMarksActive());
        assertTrue(runtimeState().isDnsResolverAttached());

        WireGuardProviderStatusView disabled = service.disableProfile(1);
        assertEquals("DISABLED", disabled.getState());
        assertFalse(disabled.isEnabled());
        assertFalse(disabled.isGuardActive());
        assertFalse(disabled.isDnsResolverAttached());
        assertFalse(storedProfile(1).isEnabled());
        verify(controlService).down();
        verify(routingController).deleteWireGuardProviderRoute(7);
        verify(eblockerDnsServer).useDefaultResolver(eq(devices.get(0)));
        verify(eblockerDnsServer).removeWireGuardProviderResolver(1);
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(1);
        assertNull(runtimeState().getRoute());
    }

    @Test
    void degradedKillSwitchFalseFallsBackToWanRestoresDefaultAndRecovers() {
        WireGuardProviderProfile profile = profile(1);
        profile.setKillSwitch(false);
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        service.enableProfile(1);
        assertTrue(runtimeState().isDnsResolverAttached());
        Mockito.clearInvocations(routingController, squidConfigController, eblockerDnsServer);
        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 200L));
        assertTrue(scheduler.runNext());
        WireGuardProviderStatusView degraded = service.getStatus();
        assertEquals("DEGRADED", degraded.getState());
        assertEquals("handshake_stale", degraded.getLastError());
        assertFalse(degraded.isGuardActive());
        assertFalse(degraded.isKillSwitchActive());
        assertFalse(degraded.isDnsResolverAttached());
        assertFalse(runtimeState().isMarksActive());
        assertFalse(runtimeState().isGuardActive());
        verify(routingController).clearWireGuardProviderRoutes(7);
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(1);
        verify(squidConfigController).updateSquidConfig();
        verify(eblockerDnsServer).useDefaultResolver(eq(devices.get(0)));
        verify(eblockerDnsServer).removeWireGuardProviderResolver(1);

        helperStatus.set(helperStatus(1_700_000_000L + 200L, 11L, 22L));
        Mockito.clearInvocations(routingController, squidConfigController, eblockerDnsServer);
        assertTrue(scheduler.runNext());
        assertEquals("CONNECTED", runtimeState().getState());
        assertTrue(runtimeState().isMarksActive());
        assertFalse(runtimeState().isGuardActive());
        assertTrue(runtimeState().isDnsResolverAttached());
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"),
                eq(List.of("0.0.0.0/0")));
        verify(squidConfigController).updateWireGuardProviderDevicesAcl(eq(1), any());
        verify(eblockerDnsServer).addWireGuardProviderResolver(eq(1), eq(List.of("10.99.0.53")),
                eq("10.99.0.2"), eq(null));
    }

    @Test
    void keepaliveZeroTreatsStaleHandshakeAsInformational() {
        WireGuardProviderProfile profile = profile(1);
        profile.getPeers().get(0).setPersistentKeepalive(0);
        storeProfile(profile);
        service.enableProfile(1);
        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 500L));
        assertTrue(scheduler.runNext());
        assertEquals("CONNECTED", runtimeState().getState());
    }

    @Test
    void switchingProfileInstallsTargetGuardsDuringSwitchAndCleansSource() {
        WireGuardProviderProfile first = profile(1);
        first.getPeers().get(0).setEndpoint("a.example.com");
        first.getPeers().get(0).setPort(51820);
        first.setAddresses(List.of("10.99.0.2/32", "fd00::2/128"));
        first.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        first.setDnsServers(List.of("10.99.0.53"));
        first.setAcceptDnsLeak(false);
        storeProfile(first);
        Device secondDevice = new Device();
        secondDevice.setId("dev2");
        secondDevice.setName("Phone");
        devices.add(secondDevice);
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        second.getPeers().get(0).setEndpoint("b.example.com");
        second.getPeers().get(0).setPort(51821);
        second.setAddresses(List.of("10.98.0.2/32", "fd00::3/128"));
        second.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        second.setDnsServers(List.of("10.98.0.53"));
        second.setAcceptDnsLeak(false);
        second.setDeviceIds(new java.util.LinkedHashSet<>(Set.of("dev2")));
        storeProfile(second);
        when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        when(systemProbe.isIpv6ForwardingEnabled()).thenReturn(true);
        when(systemProbe.isIp6TablesNatAvailable()).thenReturn(true);
        service.enableProfile(1);
        assertEquals(7, runtimeState().getRoute());
        scheduler.clear();

        List<String> observedStates = new ArrayList<>();
        List<Boolean> observedGuards = new ArrayList<>();
        List<List<String>> observedGuardsDevices = new ArrayList<>();
        Mockito.doAnswer(inv -> {
            observedStates.add(runtimeState().getState());
            observedGuards.add(runtimeState().isGuardActive());
            observedGuardsDevices.add(runtimeState().getGuardDeviceIds());
            return null;
        }).when(networkStateMachine).updateFirewall();
        Mockito.clearInvocations(routingController, squidConfigController, eblockerDnsServer, controlService);

        WireGuardProviderStatusView status = service.enableProfile(2);
        assertEquals("CONNECTED", status.getState());
        assertEquals(2, status.getActiveProfileId());
        assertEquals("Second", status.getActiveProfileName());
        assertEquals(8, status.getRoute());
        assertEquals("b.example.com", status.getEndpointHost());
        assertEquals(51821, status.getEndpointPort());
        assertEquals("b.example.com", runtimeState().getEndpointHost());
        assertEquals(51821, runtimeState().getEndpointPort());
        assertFalse(status.isGuardActive());
        assertTrue(status.isDnsResolverAttached());
        assertTrue(storedProfile(2).isEnabled());
        assertFalse(storedProfile(1).isEnabled());
        assertTrue(observedStates.contains("SWITCHING"));
        assertTrue(observedGuards.get(observedStates.indexOf("SWITCHING")));
        assertEquals(List.of("dev1", "dev2"), observedGuardsDevices.get(observedStates.indexOf("SWITCHING")));

        verify(controlService).up(eq(second), eq(8), eq(1280));
        verify(routingController).setWireGuardProviderRoutes(eq(8), eq("wg1"),
                eq(List.of("0.0.0.0/0", "::/0")));
        verify(routingController).deleteWireGuardProviderRoute(7);
        verify(squidConfigController).updateWireGuardProviderDevicesAcl(eq(2), any());
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(1);
        verify(eblockerDnsServer).useWireGuardProviderResolver(eq(secondDevice), eq(2));
        verify(eblockerDnsServer).useDefaultResolver(eq(devices.get(0)));
        verify(eblockerDnsServer).removeWireGuardProviderResolver(1);
        assertFalse(runtimeState().isGuardActive());
        assertTrue(runtimeState().getGuardDeviceIds().isEmpty());
        assertEquals(5000L, scheduler.nextDelay());
    }

    @Test
    void switchingFailureRestoresSourceRuntimeRulesDnsAndCleansTargetArtifacts() {
        WireGuardProviderProfile first = profile(1);
        first.getPeers().get(0).setEndpoint("a.example.com");
        first.getPeers().get(0).setPort(51820);
        first.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        first.setDnsServers(List.of("10.99.0.53"));
        first.setAcceptDnsLeak(false);
        storeProfile(first);
        Device secondDevice = new Device();
        secondDevice.setId("dev2");
        secondDevice.setName("Phone");
        devices.add(secondDevice);
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        second.getPeers().get(0).setEndpoint("b.example.com");
        second.getPeers().get(0).setPort(51821);
        second.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        second.setDnsServers(List.of("10.98.0.53"));
        second.setAcceptDnsLeak(false);
        second.setDeviceIds(new java.util.LinkedHashSet<>(Set.of("dev2")));
        storeProfile(second);
        service.enableProfile(1);
        assertEquals(7, runtimeState().getRoute());
        scheduler.clear();
        Mockito.clearInvocations(controlService, routingController, squidConfigController, eblockerDnsServer);

        Mockito.doAnswer(inv -> {
            WireGuardProviderProfile p = inv.getArgument(0);
            if (p != null && p.getId() == 2) {
                throw new IllegalStateException("target up failed");
            }
            return null;
        }).when(controlService).up(any(), anyInt(), anyInt());

        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(2));
        assertEquals("handshake_failed", exception.getResponse().getError());
        assertEquals("profile_switch_failed", exception.getResponse().getReason());

        WireGuardProviderStatusView status = service.getStatus();
        assertEquals("CONNECTED", status.getState());
        assertEquals(1, status.getActiveProfileId());
        assertEquals(7, status.getRoute());
        assertEquals("a.example.com", status.getEndpointHost());
        assertEquals(51820, status.getEndpointPort());
        assertEquals("a.example.com", runtimeState().getEndpointHost());
        assertEquals(51820, runtimeState().getEndpointPort());
        assertTrue(status.isDnsResolverAttached());
        assertFalse(status.isGuardActive());
        assertTrue(storedProfile(1).isEnabled());
        assertFalse(storedProfile(2).isEnabled());
        assertEquals("CONNECTED", runtimeState().getState());
        assertEquals(List.of("dev1"), runtimeState().getDeviceIds());
        // Target artifacts are cleaned; source route 7 is kept and restored.
        verify(controlService).up(eq(second), eq(8), eq(1420));
        verify(controlService).up(eq(first), eq(7), eq(1420));
        verify(routingController).deleteWireGuardProviderRoute(8);
        verify(routingController, never()).deleteWireGuardProviderRoute(7);
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(2);
        verify(eblockerDnsServer).removeWireGuardProviderResolver(2);
        verify(eblockerDnsServer).useWireGuardProviderResolver(eq(devices.get(0)), eq(1));
        verify(eblockerDnsServer, never()).removeWireGuardProviderResolver(1);
        // A health poll is scheduled again for the restored profile.
        assertEquals(5000L, scheduler.nextDelay());
    }

    @Test
    void switchingFailureWhenSourceRestoreFailsKeepsGuardForBothProfiles() {
        WireGuardProviderProfile first = profile(1);
        storeProfile(first);
        Device secondDevice = new Device();
        secondDevice.setId("dev2");
        secondDevice.setName("Phone");
        devices.add(secondDevice);
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        second.setDeviceIds(new java.util.LinkedHashSet<>(Set.of("dev2")));
        storeProfile(second);
        service.enableProfile(1);
        scheduler.clear();
        Mockito.clearInvocations(controlService, routingController, squidConfigController);

        AtomicBoolean afterInitial = new AtomicBoolean(true);
        Mockito.doAnswer(inv -> {
            if (afterInitial.getAndSet(false)) {
                throw new IllegalStateException("switch up failed");
            }
            throw new IllegalStateException("restore up failed");
        }).when(controlService).up(any(), anyInt(), anyInt());

        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(2));
        assertEquals("profile_switch_failed", exception.getResponse().getReason());
        WireGuardProviderRuntimeState runtime = runtimeState();
        assertEquals("ERROR", runtime.getState());
        assertEquals(1, runtime.getActiveProfileId());
        assertEquals(7, runtime.getRoute());
        assertTrue(runtime.isGuardActive());
        assertTrue(runtime.isKillSwitch());
        assertTrue(runtime.isMarksActive());
        assertEquals(List.of("dev1", "dev2"), runtime.getGuardDeviceIds());
        assertEquals("profile_switch_failed", runtime.getLastError());
        assertTrue(storedProfile(1).isEnabled());
        assertFalse(storedProfile(2).isEnabled());
        verify(routingController).deleteWireGuardProviderRoute(8);
        verify(routingController, never()).deleteWireGuardProviderRoute(7);
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(2);
        WireGuardProviderStatusView status = service.getStatus();
        assertEquals("ERROR", status.getState());
        assertTrue(status.isGuardActive());
    }

    @Test
    void explicitDisableAfterDegradedRemovesGuardResolverAndRules() {
        WireGuardProviderProfile profile = profile(1);
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setKillSwitch(true);
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        service.enableProfile(1);
        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 181L));
        assertTrue(scheduler.runNext());
        assertEquals("DEGRADED", runtimeState().getState());
        assertTrue(runtimeState().isGuardActive());

        WireGuardProviderStatusView status = service.disableProfile(1);
        assertEquals("DISABLED", status.getState());
        assertFalse(status.isEnabled());
        assertFalse(status.isGuardActive());
        assertFalse(runtimeState().isMarksActive());
        assertFalse(status.isDnsResolverAttached());
        assertEquals("DISABLED", runtimeState().getState());
        assertNull(runtimeState().getRoute());
        verify(controlService).down();
        verify(routingController).deleteWireGuardProviderRoute(7);
        verify(eblockerDnsServer).removeWireGuardProviderResolver(1);
        verify(eblockerDnsServer).useDefaultResolver(eq(devices.get(0)));
    }

    @Test
    void enableIpv6ProfilePreflightGatesFeatureForwardingNat66AndDnsIndividually() {
        WireGuardProviderProfile profile = profile(1);
        profile.setAddresses(List.of("10.99.0.2/32", "fd00::2/128"));
        storeProfile(profile);

        WireGuardProviderPreflightReport noFeature = service.getPreflight(1);
        assertTrue(noFeature.isBlocked());
        assertEquals("FAIL", check(noFeature, "ipv6_feature").getStatus());
        assertEquals("disabled", check(noFeature, "ipv6_feature").getValue());
        assertEquals("FAIL", check(noFeature, "ipv6_forwarding").getStatus());
        assertEquals("FAIL", check(noFeature, "ipv6_nat66").getStatus());

        when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        WireGuardProviderPreflightReport noForwarding = service.getPreflight(1);
        assertEquals("PASS", check(noForwarding, "ipv6_feature").getStatus());
        assertEquals("FAIL", check(noForwarding, "ipv6_forwarding").getStatus());
        assertEquals("forwarding_disabled", check(noForwarding, "ipv6_readiness").getValue());

        when(systemProbe.isIpv6ForwardingEnabled()).thenReturn(true);
        WireGuardProviderPreflightReport noNat = service.getPreflight(1);
        assertEquals("FAIL", check(noNat, "ipv6_nat66").getStatus());
        assertEquals("nat66_unavailable", check(noNat, "ipv6_readiness").getValue());

        when(systemProbe.isIp6TablesNatAvailable()).thenReturn(true);
        WireGuardProviderPreflightReport ready = service.getPreflight(1);
        assertEquals("PASS", check(ready, "ipv6_nat66").getStatus());
        assertEquals("PASS", check(ready, "ipv6_dns").getStatus());
        assertEquals("PASS", check(ready, "ipv6_readiness").getStatus());
        assertEquals("dual_stack", check(ready, "ipv6_readiness").getValue());

        when(eblockerDnsServer.isEnabled()).thenReturn(false);
        WireGuardProviderPreflightReport noDns = service.getPreflight(1);
        assertEquals("FAIL", check(noDns, "ipv6_dns").getStatus());
        assertEquals("disabled", check(noDns, "ipv6_dns").getValue());
        assertEquals("dns_disabled", check(noDns, "ipv6_readiness").getValue());
    }

    @Test
    void switchingTargetActivationFailureRollsBackAndRemovesTargetResolverAndRoute() {
        WireGuardProviderProfile first = profile(1);
        first.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        first.setDnsServers(List.of("10.99.0.53"));
        first.setAcceptDnsLeak(false);
        storeProfile(first);
        Device secondDevice = new Device();
        secondDevice.setId("dev2");
        secondDevice.setName("Phone");
        devices.add(secondDevice);
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        second.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        second.setDnsServers(List.of("10.98.0.53"));
        second.setAcceptDnsLeak(false);
        second.setDeviceIds(new java.util.LinkedHashSet<>(Set.of("dev2")));
        storeProfile(second);
        service.enableProfile(1);
        Mockito.clearInvocations(controlService, routingController, squidConfigController, eblockerDnsServer);
        Mockito.doThrow(new IllegalStateException("route failed"))
                .when(routingController).setWireGuardProviderRoutes(eq(8), eq("wg1"), any());

        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(2));
        assertEquals("handshake_failed", exception.getResponse().getError());
        assertEquals("profile_switch_failed", exception.getResponse().getReason());

        WireGuardProviderStatusView status = service.getStatus();
        assertEquals("CONNECTED", status.getState());
        assertEquals(1, status.getActiveProfileId());
        assertEquals(7, status.getRoute());
        assertTrue(status.isDnsResolverAttached());
        assertFalse(status.isGuardActive());
        verify(routingController).deleteWireGuardProviderRoute(8);
        verify(routingController, never()).deleteWireGuardProviderRoute(7);
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(2);
        verify(eblockerDnsServer).removeWireGuardProviderResolver(2);
        verify(eblockerDnsServer).useWireGuardProviderResolver(eq(devices.get(0)), eq(1));
        assertFalse(storedProfile(2).isEnabled());
        assertTrue(storedProfile(1).isEnabled());
    }

    @Test
    void dnsProfileRoutesDnsServersViaProviderTableRulesAndCleansOnDisable() {
        when(featureToggleRouter.isIp6Enabled()).thenReturn(true);
        when(systemProbe.isIpv6ForwardingEnabled()).thenReturn(true);
        when(systemProbe.isIp6TablesNatAvailable()).thenReturn(true);
        WireGuardProviderProfile profile = profile(1);
        profile.setAddresses(List.of("10.99.0.2/32", "fd00::2/128"));
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53", "2001:db8::53"));
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);

        service.enableProfile(1);
        verify(routingController).setWireGuardProviderDnsRules(7,
                List.of("10.99.0.53", "2001:db8::53"));
        assertEquals(List.of("10.99.0.53", "2001:db8::53"), runtimeState().getDnsServerAddresses());

        Mockito.clearInvocations(routingController, eblockerDnsServer);
        service.disableProfile(1);
        verify(routingController).deleteWireGuardProviderRoute(7);
        verify(eblockerDnsServer).removeWireGuardProviderResolver(1);
        verify(eblockerDnsServer).useDefaultResolver(eq(devices.get(0)));
        assertTrue(runtimeState().getDnsServerAddresses().isEmpty());
    }

    @Test
    void errorWithRouteRetryReusesExistingRouteAndCleansStaleTable() {
        storeProfile(profile(1));
        service.enableProfile(1);
        assertEquals(7, runtimeState().getRoute());
        // Induce double-failure ERROR-with-route/guard.
        Mockito.doThrow(new IllegalStateException("up failed")).when(controlService).up(any(), anyInt(), anyInt());
        WireGuardProviderRoutingRequest lanOnly = new WireGuardProviderRoutingRequest();
        lanOnly.setRoutingMode("LAN_ONLY");
        lanOnly.setCustomAllowedIps(List.of());
        assertThrows(WireGuardProviderConflictException.class, () -> service.updateRouting(1, lanOnly));
        assertEquals("ERROR", runtimeState().getState());
        assertEquals(7, runtimeState().getRoute());
        assertTrue(runtimeState().isGuardActive());

        // Retry enable succeeds and must reuse route 7, not allocate/leak a new pool id.
        Mockito.doNothing().when(controlService).up(any(), anyInt(), anyInt());
        Mockito.clearInvocations(controlService, routingController, squidConfigController, networkStateMachine);
        WireGuardProviderStatusView status = service.enableProfile(1);
        assertEquals("CONNECTED", status.getState());
        assertEquals(7, status.getRoute());
        assertEquals(7, runtimeState().getRoute());
        verify(routingController, never()).createWireGuardProviderRoute();
        verify(routingController).clearWireGuardProviderRoutes(7);
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"), eq(List.of("0.0.0.0/0")));
        verify(routingController, never()).deleteWireGuardProviderRoute(7);
        verify(squidConfigController).clearWireGuardProviderDevicesAcl(1);
        verify(controlService).up(eq(storedProfile(1)), eq(7), eq(1420));
    }

    @Test
    void switchingDoubleFailureWithKillSwitchFalseRestoresDefaultDns() {
        WireGuardProviderProfile first = profile(1);
        first.setKillSwitch(false);
        first.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        first.setDnsServers(List.of("10.99.0.53"));
        first.setAcceptDnsLeak(false);
        storeProfile(first);
        Device secondDevice = new Device();
        secondDevice.setId("dev2");
        secondDevice.setName("Phone");
        devices.add(secondDevice);
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        second.setKillSwitch(false);
        second.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        second.setDnsServers(List.of("10.98.0.53"));
        second.setAcceptDnsLeak(false);
        second.setDeviceIds(new java.util.LinkedHashSet<>(Set.of("dev2")));
        storeProfile(second);
        service.enableProfile(1);
        assertTrue(runtimeState().isDnsResolverAttached());
        Mockito.clearInvocations(controlService, routingController, squidConfigController, eblockerDnsServer);

        AtomicBoolean firstUp = new AtomicBoolean(true);
        Mockito.doAnswer(inv -> {
            if (firstUp.getAndSet(false)) {
                throw new IllegalStateException("target up failed");
            }
            throw new IllegalStateException("restore up failed");
        }).when(controlService).up(any(), anyInt(), anyInt());

        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(2));
        assertEquals("profile_switch_failed", exception.getResponse().getReason());
        WireGuardProviderRuntimeState runtime = runtimeState();
        assertEquals("ERROR", runtime.getState());
        assertFalse(runtime.isGuardActive());
        assertFalse(runtime.isMarksActive());
        assertFalse(runtime.isDnsResolverAttached());
        assertFalse(runtime.isKillSwitch());
        assertTrue(storedProfile(1).isEnabled());
        assertFalse(storedProfile(2).isEnabled());
        verify(eblockerDnsServer).useDefaultResolver(eq(devices.get(0)));
        verify(eblockerDnsServer).removeWireGuardProviderResolver(1);
        verify(eblockerDnsServer, never()).addWireGuardProviderResolver(eq(1), any(), any(), any());
        verify(routingController).clearWireGuardProviderRoutes(7);
        WireGuardProviderStatusView status = service.getStatus();
        assertEquals("ERROR", status.getState());
        assertFalse(status.isGuardActive());
        assertFalse(status.isDnsResolverAttached());
    }

    @Test
    void degradedProfileDeviceEditUpdatesDnsMappingsAndGuard() {
        Device dev2 = new Device();
        dev2.setId("dev2");
        dev2.setName("Phone");
        devices.add(dev2);
        WireGuardProviderProfile profile = profile(1);
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setKillSwitch(true);
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        service.enableProfile(1);
        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 181L));
        assertTrue(scheduler.runNext());
        assertEquals("DEGRADED", runtimeState().getState());
        Mockito.clearInvocations(eblockerDnsServer, networkStateMachine);

        String addDevice = "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"routingMode\":\"FULL_TUNNEL\",\"killSwitch\":true,"
                + "\"dnsMode\":\"PROFILE\",\"dnsServers\":[\"10.99.0.53\"],"
                + "\"deviceIds\":[\"dev1\",\"dev2\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY
                + "\",\"endpoint\":\"vpn.example.com\",\"port\":51820,\"persistentKeepalive\":25}]}";
        service.updateProfile(1, addDevice.getBytes(StandardCharsets.UTF_8), false);
        assertEquals(List.of("dev1", "dev2"), runtimeState().getDeviceIds());
        assertTrue(runtimeState().isGuardActive());
        assertTrue(runtimeState().isDnsResolverAttached());
        verify(eblockerDnsServer).useWireGuardProviderResolver(eq(dev2), eq(1));
        verify(eblockerDnsServer).addWireGuardProviderResolver(eq(1), eq(List.of("10.99.0.53")),
                eq("10.99.0.2"), eq(null));
        verify(networkStateMachine).updateFirewall();

        Mockito.clearInvocations(eblockerDnsServer, networkStateMachine);
        String removeDevice = "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"routingMode\":\"FULL_TUNNEL\",\"killSwitch\":true,"
                + "\"dnsMode\":\"PROFILE\",\"dnsServers\":[\"10.99.0.53\"],"
                + "\"deviceIds\":[\"dev2\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY
                + "\",\"endpoint\":\"vpn.example.com\",\"port\":51820,\"persistentKeepalive\":25}]}";
        service.updateProfile(1, removeDevice.getBytes(StandardCharsets.UTF_8), false);
        assertEquals(List.of("dev2"), runtimeState().getDeviceIds());
        verify(eblockerDnsServer).useDefaultResolver(eq(devices.get(0)));
        verify(eblockerDnsServer).useWireGuardProviderResolver(eq(dev2), eq(1));
        verify(networkStateMachine).updateFirewall();
    }

    @Test
    void degradedRoutingAndDnsModeEditsRefreshRoutesResolverAndFirewall() {
        WireGuardProviderProfile profile = profile(1);
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setKillSwitch(true);
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        service.enableProfile(1);
        clock.setInstant(Instant.ofEpochSecond(1_700_000_000L + 181L));
        assertTrue(scheduler.runNext());
        assertEquals("DEGRADED", runtimeState().getState());
        Mockito.clearInvocations(routingController, eblockerDnsServer, networkStateMachine, squidConfigController);

        WireGuardProviderRoutingRequest custom = new WireGuardProviderRoutingRequest();
        custom.setRoutingMode("CUSTOM");
        custom.setCustomAllowedIps(List.of("10.0.0.0/8"));
        service.updateRouting(1, custom);
        assertEquals(List.of("10.0.0.0/8"), runtimeState().getEffectiveIpv4Cidrs());
        assertEquals("CUSTOM", runtimeState().getRoutingMode());
        assertTrue(runtimeState().isGuardActive());
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"), eq(List.of("10.0.0.0/8")));
        verify(routingController).setWireGuardProviderDnsRules(eq(7), eq(List.of("10.99.0.53")));
        verify(networkStateMachine).updateFirewall();

        Mockito.clearInvocations(routingController, eblockerDnsServer, networkStateMachine, squidConfigController);
        String toDefaultDns = "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"routingMode\":\"CUSTOM\",\"customAllowedIps\":[\"10.0.0.0/8\"],"
                + "\"killSwitch\":true,\"acceptDnsLeak\":true,\"dnsMode\":\"DEFAULT\","
                + "\"deviceIds\":[\"dev1\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY
                + "\",\"endpoint\":\"vpn.example.com\",\"port\":51820,\"persistentKeepalive\":25}]}";
        service.updateProfile(1, toDefaultDns.getBytes(StandardCharsets.UTF_8), false);
        assertEquals("DEFAULT", storedProfile(1).getDnsMode().name());
        assertFalse(runtimeState().isDnsResolverAttached());
        assertEquals(List.of(), runtimeState().getDnsServerAddresses());
        assertTrue(runtimeState().isGuardActive());
        verify(eblockerDnsServer).useDefaultResolver(eq(devices.get(0)));
        verify(eblockerDnsServer).removeWireGuardProviderResolver(1);
        verify(routingController).setWireGuardProviderDnsRules(eq(7), eq(List.of()));
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"), eq(List.of("10.0.0.0/8")));
        verify(networkStateMachine).updateFirewall();
    }

    @Test
    void errorWithGuardDnsEditReregistersResolverAndRoutes() {
        WireGuardProviderProfile profile = profile(1);
        profile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        profile.setDnsServers(List.of("10.99.0.53"));
        profile.setKillSwitch(true);
        profile.setAcceptDnsLeak(false);
        storeProfile(profile);
        service.enableProfile(1);
        // Induce restart double failure -> ERROR with guard + attached resolver.
        Mockito.doThrow(new IllegalStateException("up failed")).when(controlService).up(any(), anyInt(), anyInt());
        WireGuardProviderRoutingRequest lanOnly = new WireGuardProviderRoutingRequest();
        lanOnly.setRoutingMode("LAN_ONLY");
        lanOnly.setCustomAllowedIps(List.of());
        assertThrows(WireGuardProviderConflictException.class, () -> service.updateRouting(1, lanOnly));
        assertEquals("ERROR", runtimeState().getState());
        assertTrue(runtimeState().isGuardActive());
        assertTrue(runtimeState().isDnsResolverAttached());
        Mockito.clearInvocations(routingController, eblockerDnsServer, networkStateMachine, squidConfigController);

        String edit = "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"routingMode\":\"FULL_TUNNEL\",\"killSwitch\":true,"
                + "\"dnsMode\":\"PROFILE\",\"dnsServers\":[\"10.99.0.54\"],"
                + "\"deviceIds\":[\"dev1\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_KEY
                + "\",\"endpoint\":\"vpn.example.com\",\"port\":51820,\"persistentKeepalive\":25}]}";
        service.updateProfile(1, edit.getBytes(StandardCharsets.UTF_8), false);
        assertEquals("ERROR", runtimeState().getState());
        assertTrue(runtimeState().isGuardActive());
        assertTrue(runtimeState().isDnsResolverAttached());
        assertEquals(List.of("0.0.0.0/0"), runtimeState().getEffectiveIpv4Cidrs());
        assertEquals(List.of("10.99.0.54"), runtimeState().getDnsServerAddresses());
        verify(routingController).setWireGuardProviderRoutes(eq(7), eq("wg1"), eq(List.of("0.0.0.0/0")));
        verify(routingController).setWireGuardProviderDnsRules(eq(7), eq(List.of("10.99.0.54")));
        verify(eblockerDnsServer).addWireGuardProviderResolver(eq(1), eq(List.of("10.99.0.54")),
                eq("10.99.0.2"), eq(null));
        verify(eblockerDnsServer).useWireGuardProviderResolver(eq(devices.get(0)), eq(1));
        verify(networkStateMachine).updateFirewall();
    }

    @Test
    void doubleFailureSwitchStatusDerivesKillSwitchConfiguredFromActiveProfile() {
        WireGuardProviderProfile first = profile(1);
        first.setKillSwitch(false);
        first.setAcceptDnsLeak(true);
        storeProfile(first);
        Device secondDevice = new Device();
        secondDevice.setId("dev2");
        secondDevice.setName("Phone");
        devices.add(secondDevice);
        WireGuardProviderProfile second = profile(2);
        second.setName("Second");
        second.setKillSwitch(true);
        second.setAcceptDnsLeak(true);
        second.setDeviceIds(new java.util.LinkedHashSet<>(Set.of("dev2")));
        storeProfile(second);
        service.enableProfile(1);
        WireGuardProviderStatusView connected = service.getStatus();
        assertFalse(connected.isKillSwitchConfigured());
        assertFalse(connected.isKillSwitchActive());

        AtomicBoolean firstUp = new AtomicBoolean(true);
        Mockito.doAnswer(inv -> {
            if (firstUp.getAndSet(false)) {
                throw new IllegalStateException("target up failed");
            }
            throw new IllegalStateException("restore up failed");
        }).when(controlService).up(any(), anyInt(), anyInt());
        WireGuardProviderConflictException exception = assertThrows(WireGuardProviderConflictException.class,
                () -> service.enableProfile(2));
        assertEquals("profile_switch_failed", exception.getResponse().getReason());

        WireGuardProviderStatusView status = service.getStatus();
        assertEquals("ERROR", status.getState());
        assertEquals(1, status.getActiveProfileId());
        // Guard is enforced because target B has killSwitch=true, but the
        // configured flag must reflect active profile A (killSwitch=false).
        assertTrue(status.isGuardActive());
        assertTrue(status.isKillSwitchActive());
        assertFalse(status.isKillSwitchConfigured());
        assertEquals("ERROR", runtimeState().getState());
        assertTrue(runtimeState().isGuardActive());
        assertTrue(runtimeState().isKillSwitch());
    }

    @Test
    void backupExportIncludesEncryptedReadyProfilesAndActiveIntent() {
        WireGuardProviderProfile profile = profile(1);
        profile.setDescription("Office");
        profile.setMtu(1380);
        profile.getPeers().get(0).setPresharedKey(PSK);
        storeProfile(profile);
        service.enableProfile(1);

        WireGuardProviderBackup backup = service.exportBackupState();

        assertEquals(1, backup.getEnabledProfileId());
        assertNull(backup.getActiveProfileId());
        assertNull(backup.getRuntimeState());
        assertEquals(1, backup.getProfileIdSequence());
        assertEquals(1, backup.getProfiles().size());
        WireGuardProviderProfile exported = backup.getProfiles().get(0);
        assertEquals(1, exported.getId());
        assertEquals("Work", exported.getName());
        assertEquals("Office", exported.getDescription());
        assertEquals(PRIVATE_KEY, exported.getPrivateKey());
        assertEquals(PUBLIC_KEY, exported.getPublicKey());
        assertEquals(1380, exported.getMtu());
        assertEquals(PSK, exported.getPeers().get(0).getPresharedKey());
        assertTrue(exported.isEnabled());
        assertEquals(Set.of("dev1"), exported.getDeviceIds());
    }

    @Test
    void backupRestoreQuiescesOldRuntimeRestoresProfileAndConnects() {
        WireGuardProviderProfile existing = storeProfile(profile(1));
        service.enableProfile(1);
        assertEquals("CONNECTED", service.getStatus().getState());
        assertEquals(7, runtimeState().getRoute());

        WireGuardProviderProfile restoredProfile = new WireGuardProviderProfile();
        restoredProfile.setId(3);
        restoredProfile.setName("Restored");
        restoredProfile.setDescription("Office");
        restoredProfile.setEnabled(true);
        restoredProfile.setPrivateKey(PRIVATE_KEY);
        restoredProfile.setPublicKey(PUBLIC_KEY);
        restoredProfile.setAddresses(new ArrayList<>(List.of("10.99.0.2/32")));
        restoredProfile.setDnsServers(new ArrayList<>(List.of("1.1.1.1")));
        restoredProfile.setDnsMode(WireGuardProviderDnsMode.PROFILE);
        restoredProfile.setMtu(1380);
        restoredProfile.setRoutingMode(WireGuardProviderRoutingMode.CUSTOM);
        restoredProfile.setCustomAllowedIps(new ArrayList<>(List.of("10.20.0.0/16")));
        restoredProfile.setKillSwitch(true);
        restoredProfile.setAcceptDnsLeak(true);
        restoredProfile.setDeviceIds(new java.util.LinkedHashSet<>(Set.of("dev1")));
        WireGuardProviderPeer peer = new WireGuardProviderPeer();
        peer.setPublicKey(PEER_KEY);
        peer.setPresharedKey(PSK);
        peer.setEndpoint("vpn.example.com");
        peer.setPort(51820);
        peer.setPersistentKeepalive(25);
        restoredProfile.setPeers(new ArrayList<>(List.of(peer)));
        WireGuardProviderBackup backup = new WireGuardProviderBackup();
        backup.setEnabledProfileId(3);
        backup.setActiveProfileId(3);
        backup.setRuntimeState("CONNECTED");
        backup.setProfileIdSequence(3);
        backup.setProfiles(new ArrayList<>(List.of(restoredProfile)));

        service.restoreBackupState(backup);

        InOrder order = Mockito.inOrder(controlService, routingController, squidConfigController, eblockerDnsServer);
        order.verify(controlService).delete();
        order.verify(routingController).releaseAllWireGuardProviderRoutes();
        order.verify(squidConfigController).removeOrphanWireGuardProviderAcls(Set.of());
        order.verify(eblockerDnsServer).removeOrphanWireGuardProviderResolvers(Set.of());
        Mockito.verify(routingController).cleanupStaleWireGuardProviderRoutes(List.of(7));
        verify(squidConfigController, Mockito.atLeastOnce()).updateSquidConfig();
        assertNull(storedProfile(1));
        WireGuardProviderProfile stored = storedProfile(3);
        assertNotNull(stored);
        assertEquals("Restored", stored.getName());
        assertEquals(PRIVATE_KEY, stored.getPrivateKey());
        assertEquals(PSK, stored.getPeers().get(0).getPresharedKey());
        assertEquals(List.of("1.1.1.1"), stored.getDnsServers());
        assertEquals(WireGuardProviderDnsMode.PROFILE, stored.getDnsMode());
        assertEquals(1380, stored.getMtu());
        assertEquals(WireGuardProviderRoutingMode.CUSTOM, stored.getRoutingMode());
        assertEquals(List.of("10.20.0.0/16"), stored.getCustomAllowedIps());
        assertTrue(stored.isKillSwitch());
        assertTrue(stored.isAcceptDnsLeak());
        assertEquals(Set.of("dev1"), stored.getDeviceIds());
        assertTrue(stored.isEnabled());
        assertEquals(3, stored.getId());
        assertEquals(3, sequences.get(WireGuardProviderProfile.class));

        WireGuardProviderStatusView status = service.getStatus();
        assertEquals("CONNECTED", status.getState());
        assertEquals(3, status.getActiveProfileId());
        assertEquals(8, status.getRoute());
        assertTrue(status.getHelper().isUp());
        WireGuardProviderRuntimeState runtime = runtimeState();
        assertEquals("CONNECTED", runtime.getState());
        assertEquals(8, runtime.getRoute());
        assertTrue(runtime.isMarksActive());
        assertFalse(runtime.isGuardActive());
        assertEquals(List.of("dev1"), runtime.getDeviceIds());
        assertEquals(List.of("10.20.0.0/16"), runtime.getEffectiveIpv4Cidrs());

        verify(controlService).up(eq(stored), eq(8), eq(1380));
        verify(routingController).setWireGuardProviderRoutes(eq(8), eq("wg1"), eq(List.of("10.20.0.0/16")));
        verify(routingController).setWireGuardProviderDnsRules(eq(8), eq(List.of("1.1.1.1")));
        verify(eblockerDnsServer).addWireGuardProviderResolver(eq(3), eq(List.of("1.1.1.1")),
                eq("10.99.0.2"), eq(null));
        verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void backupRestoreLeavesProfileDisabledWhenServerIsActive() {
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.LITE);
        WireGuardProviderBackup backup = singleProfileBackup(3);

        service.restoreBackupState(backup);

        WireGuardProviderProfile stored = storedProfile(3);
        assertNotNull(stored);
        assertFalse(stored.isEnabled());
        assertEquals("DISABLED", service.getStatus().getState());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
        verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void backupRestoreLeavesProviderDisabledWhenServerTransitionIsReserved() {
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.AUS);
        when(serverService.isProviderActivationBlocked()).thenReturn(true);
        WireGuardProviderBackup backup = singleProfileBackup(3);

        service.restoreBackupState(backup);

        WireGuardProviderProfile stored = storedProfile(3);
        assertNotNull(stored);
        assertFalse(stored.isEnabled());
        assertEquals("DISABLED", service.getStatus().getState());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
        verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void backupRestoreRecheckSkipsStartWhenServerReservationAppearsAfterProfilesRestored() {
        WireGuardServerService raceServer = Mockito.mock(WireGuardServerService.class);
        when(raceServer.getMode()).thenReturn(WireGuardExperimentMode.AUS);
        when(raceServer.isProviderActivationBlocked()).thenReturn(false, true);
        WireGuardProviderService raceService = new WireGuardProviderService(dataSource, developerModeService,
                raceServer, controlService, validator, confParser, routingController, squidConfigController,
                networkStateMachine, deviceService, anonymousService, systemProbe,
                eblockerDnsServer, featureToggleRouter, clock, scheduler, 60L, 10L, 180L, 5000L);

        raceService.restoreBackupState(singleProfileBackup(3));

        assertFalse(storedProfile(3).isEnabled());
        assertEquals("DISABLED", raceService.getStatus().getState());
        verify(controlService, never()).up(any(), anyInt(), anyInt());
    }

    @Test
    void backupRestoreWithInactiveDeveloperPersistsIntentAndBootConnects() {
        when(developerModeService.isActive()).thenReturn(false);
        WireGuardProviderBackup backup = singleProfileBackup(3);

        service.restoreBackupState(backup);

        assertEquals("DISABLED", service.getStatus().getState());
        assertTrue(storedProfile(3).isEnabled());
        verify(controlService, never()).up(any(), anyInt(), anyInt());

        when(developerModeService.isActive()).thenReturn(true);
        service.init();
        assertEquals("CONNECTED", service.getStatus().getState());
        assertEquals(3, service.getStatus().getActiveProfileId());
        assertTrue(storedProfile(3).isEnabled());
        verify(controlService).up(eq(storedProfile(3)), anyInt(), eq(1420));
    }

    @Test
    void backupRestoreStartFailureLeavesDisabledAndNoStaleRules() {
        helperUpShouldFail.set(true);
        WireGuardProviderBackup backup = singleProfileBackup(3);

        service.restoreBackupState(backup);

        assertEquals("DISABLED", service.getStatus().getState());
        assertFalse(storedProfile(3).isEnabled());
        WireGuardProviderRuntimeState runtime = runtimeState();
        assertEquals("DISABLED", runtime.getState());
        assertNull(runtime.getRoute());
        assertFalse(runtime.isGuardActive());
        assertFalse(runtime.isMarksActive());
        verify(controlService).down();
        verify(controlService, Mockito.atLeastOnce()).delete();
        verify(routingController, Mockito.atLeastOnce()).releaseAllWireGuardProviderRoutes();
        verify(squidConfigController, Mockito.atLeastOnce()).removeOrphanWireGuardProviderAcls(Set.of());
        verify(squidConfigController, Mockito.atLeastOnce()).updateSquidConfig();
        verify(eblockerDnsServer, Mockito.atLeastOnce()).removeOrphanWireGuardProviderResolvers(Set.of());
        verify(networkStateMachine, Mockito.atLeastOnce()).updateFirewall();
    }

    @Test
    void backupRestoreDropsConflictingTorDeviceAndKeepsGuardConsistent() {
        devices.get(0).setRouteThroughTor(true);
        WireGuardProviderBackup backup = singleProfileBackup(3);

        service.restoreBackupState(backup);

        assertEquals("CONNECTED", service.getStatus().getState());
        assertTrue(storedProfile(3).getDeviceIds().isEmpty());
        assertTrue(runtimeState().getDeviceIds().isEmpty());
        assertFalse(runtimeState().isGuardActive());
    }

    @Test
    void backupRestoreRejectsInvalidBackupBeforeAnyMutation() {
        WireGuardProviderBackup backup = singleProfileBackup(3);
        backup.getProfiles().get(0).setPrivateKey("not-a-key");

        assertThrows(IllegalArgumentException.class, () -> service.restoreBackupState(backup));

        Mockito.verifyNoInteractions(controlService, routingController, squidConfigController,
                eblockerDnsServer, networkStateMachine, dataSource);
    }

    @Test
    void backupRoundTripRestoresEquivalentClientConfigAndHandshakeConfig() {
        WireGuardProviderProfile profile = profile(1);
        profile.setDescription("Office");
        profile.setDnsMode(WireGuardProviderDnsMode.DEFAULT);
        profile.getPeers().get(0).setPresharedKey(PSK);
        storeProfile(profile);
        service.enableProfile(1);
        String before = service.getClientConfig(1).getConfiguration();
        WireGuardProviderBackup backup = service.exportBackupState();

        service.reset();
        assertTrue(((WireGuardProviderProfile) stores.getOrDefault(
                WireGuardProviderProfile.class, Map.of()).get(1)) == null);
        sequencelessReset();
        service.restoreBackupState(backup);

        String after = service.getClientConfig(1).getConfiguration();
        assertEquals(before, after);
        assertTrue(after.contains("PrivateKey = " + PRIVATE_KEY));
        assertTrue(after.contains("PresharedKey = " + PSK));
        assertTrue(after.contains("Endpoint = vpn.example.com:51820"));
        assertEquals("CONNECTED", service.getStatus().getState());
    }

    private void sequencelessReset() {
        // restoreBackupState uses the backed-up id sequence; make sure the
        // reset-to-zero wipe does not leave a lower sequence after restore.
        assertEquals(0, sequences.getOrDefault(WireGuardProviderProfile.class, 0));
    }

    private WireGuardProviderBackup singleProfileBackup(int id) {
        WireGuardProviderProfile profile = profile(id);
        profile.setEnabled(true);
        WireGuardProviderBackup backup = new WireGuardProviderBackup();
        backup.setEnabledProfileId(id);
        backup.setActiveProfileId(id);
        backup.setRuntimeState("CONNECTED");
        backup.setProfileIdSequence(id);
        backup.setProfiles(new ArrayList<>(List.of(profile)));
        return backup;
    }

    private WireGuardPreflightCheck check(WireGuardProviderPreflightReport report, String id) {
        return report.getChecks().stream().filter(c -> id.equals(c.getId())).findFirst().orElseThrow();
    }

    private WireGuardProviderProfile storedProfile(int id) {
        return (WireGuardProviderProfile) stores.getOrDefault(WireGuardProviderProfile.class, Map.of()).get(id);
    }
}
