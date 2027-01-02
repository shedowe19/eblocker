package org.eblocker.server.common.tor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.network.unix.firewall.TorStrictFirewallSnapshot;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TorStrictModeServiceTest {

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    @TempDir
    Path tempDir;

    private MutableClock clock;
    private TorControlClient control;
    private DeviceService deviceService;
    private EblockerDnsServer dnsServer;
    private NetworkStateMachine networkStateMachine;
    private SquidConfigController squidConfigController;
    private ScheduledExecutorService scheduler;
    private List<ScheduledFuture<?>> scheduledFutures;
    private TorStrictStateFile stateFile;
    private Device strictDevice;
    private List<Device> devices;
    private TorStrictModeService service;
    private Map<String, String> assignedResolvers;
    private List<String> lastBlockedIps;

    @BeforeAll
    static void startRedis() {
        redisServer = new TestRedisServer();
        redisServer.start();
        pool = redisServer.getPool();
    }

    @AfterAll
    static void stopRedis() {
        pool.close();
        redisServer.stop();
    }

    @BeforeEach
    void setUp() throws Exception {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
        clock = new MutableClock(Instant.parse("2027-01-01T10:00:00Z"));
        control = mock(TorControlClient.class);
        deviceService = mock(DeviceService.class);
        dnsServer = mock(EblockerDnsServer.class);
        assignedResolvers = new HashMap<>();
        lastBlockedIps = new ArrayList<>();
        when(dnsServer.getAssignedResolver(anyString())).thenAnswer(inv -> assignedResolvers.get(inv.getArgument(0)));
        Mockito.doAnswer(inv -> {
            Device device = inv.getArgument(0);
            assignedResolvers.put(device.getId(), "tor");
            return null;
        }).when(dnsServer).useTorResolver(Mockito.any(Device.class));
        Mockito.doAnswer(inv -> {
            Collection<String> ips = inv.getArgument(0);
            lastBlockedIps = ips == null ? new ArrayList<>() : new ArrayList<>(ips);
            return null;
        }).when(dnsServer).setStrictTorBlockedIps(Mockito.anyCollection());
        when(dnsServer.getStrictTorBlockedIps()).thenAnswer(inv -> new ArrayList<>(lastBlockedIps));
        networkStateMachine = mock(NetworkStateMachine.class);
        squidConfigController = mock(SquidConfigController.class);
        when(squidConfigController.ensureTorClientAclUpToDate()).thenReturn(true);
        scheduler = mock(ScheduledExecutorService.class);
        scheduledFutures = new ArrayList<>();
        when(scheduler.scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class)))
                .thenAnswer(inv -> {
                    ScheduledFuture<?> future = mock(ScheduledFuture.class);
                    scheduledFutures.add(future);
                    return future;
                });
        when(scheduler.schedule(any(Runnable.class), anyLong(), any(TimeUnit.class))).thenAnswer(inv -> {
            ScheduledFuture<?> future = mock(ScheduledFuture.class);
            scheduledFutures.add(future);
            return future;
        });

        strictDevice = new Device();
        strictDevice.setId("device:112233445566");
        strictDevice.setEnabled(true);
        strictDevice.setUseAnonymizationService(true);
        strictDevice.setRouteThroughTor(true);
        strictDevice.setTorStrictMode(true);
        strictDevice.setIpAddresses(List.of(Ip4Address.parse("192.168.1.50"), Ip6Address.parse("2a00:1111::50")));
        devices = new ArrayList<>(List.of(strictDevice));
        when(deviceService.getDevices(false)).thenAnswer(inv -> new ArrayList<>(devices));
        when(deviceService.getDeviceById("device:112233445566")).thenAnswer(inv -> strictDevice);
        assignedResolvers.put(strictDevice.getId(), "tor");

        setHealthy(true);
        stateFile = new TorStrictStateFile(tempDir.resolve("tor-strict.state"), clock);
        service = newService(2, 3);
    }

    private TorStrictModeService newService(long pollSeconds, long stablePolls) {
        return new TorStrictModeService(control, deviceService, dnsServer,
                () -> networkStateMachine, () -> squidConfigController,
                stateFile, pool, new ObjectMapper(), clock, pollSeconds, stablePolls, scheduler);
    }

    private TorStatusService statusFor(TorStrictModeService target) {
        return new TorStatusService(control, Mockito.mock(org.eblocker.server.common.network.TorController.class),
                null, deviceService, dnsServer, Mockito.mock(TorDisturbanceRing.class), new TorProbeHistory(),
                clock, 3L, 9053, target);
    }

    private void setHealthy(boolean healthy) {
        if (healthy) {
            Mockito.doReturn(Optional.of(new TorBootstrapPhase(
                    "NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\"",
                    "done", 100, "Done", null))).when(control).getBootstrapPhase();
            Mockito.doReturn(Optional.of(Boolean.TRUE)).when(control).isCircuitEstablished();
            Mockito.doReturn(new TorControlClient.ConfResult(true, false, null)).when(control).getConf("DisableNetwork");
        } else {
            Mockito.doReturn(Optional.empty()).when(control).getBootstrapPhase();
            Mockito.doReturn(Optional.of(Boolean.FALSE)).when(control).isCircuitEstablished();
            Mockito.doReturn(new TorControlClient.ConfResult(false, false, null)).when(control).getConf("DisableNetwork");
        }
    }

    @Test
    void bootIsUnknownFailClosedAndFirstFailedEvaluationEntersOutageAndApplies() throws Exception {
        assertEquals(TorPathState.UNKNOWN, service.getState());
        TorStrictFirewallSnapshot bootSnapshot = service.buildFirewallSnapshot(devices,
                List.of("192.168.1.2"), List.of("fe80::2"));
        assertEquals(TorPathState.UNKNOWN, bootSnapshot.getState());
        assertTrue(bootSnapshot.hasStrictDevices());
        assertTrue(bootSnapshot.getIp4Addresses().contains("192.168.1.50"));
        assertTrue(bootSnapshot.getIp6Addresses().contains("2a00:1111::50"));
        assertTrue(bootSnapshot.getMacAddresses().contains("11:22:33:44:55:66"));
        assertFalse(service.isEnforced());

        setHealthy(false);
        service.evaluateNow();

        assertEquals(TorPathState.OUTAGE, service.getState());
        assertEquals(TorPathState.OUTAGE, service.getAppliedState());
        assertTrue(service.isEnforced());
        assertTrue(service.isEnforcedFor("device:112233445566"));
        assertEquals(1, service.getGeneration());
        assertNotNull(service.getOutageSince());
        assertNotNull(service.getLastTransitionAt());
        assertNotNull(service.getAppliedAt());
        InOrder applyOrder = Mockito.inOrder(networkStateMachine, dnsServer, squidConfigController);
        applyOrder.verify(networkStateMachine).updateFirewall();
        ArgumentCaptor<Collection<String>> blocked = ArgumentCaptor.forClass(Collection.class);
        applyOrder.verify(dnsServer).setStrictTorBlockedIps(blocked.capture());
        assertTrue(blocked.getValue().contains("192.168.1.50"));
        assertTrue(blocked.getValue().contains("2a00:1111::50"));
        applyOrder.verify(squidConfigController).ensureTorClientAclUpToDate();

        String stateJson = Files.readString(stateFile.getPath());
        JsonNode root = new ObjectMapper().readTree(stateJson);
        assertEquals(1, root.get("v").asInt());
        assertEquals(1, root.get("generation").asLong());
        assertEquals("outage", root.get("torState").asText());
        assertEquals("device:112233445566", root.get("strictDevices").get(0).get("id").asText());
        assertFalse(stateJson.toLowerCase().contains("cookie"));
        assertFalse(stateJson.contains("secret"));

        try (Jedis jedis = pool.getResource()) {
            JsonNode runtime = new ObjectMapper().readTree(jedis.get(TorStrictModeService.REDIS_KEY));
            assertEquals("outage", runtime.get("state").asText());
            assertEquals(1, runtime.get("generation").asLong());
        }

        // Redis runtime state is informational only: a fresh service starts UNKNOWN fail-closed.
        TorStrictModeService restarted = newService(2, 3);
        assertEquals(TorPathState.UNKNOWN, restarted.getState());
        assertFalse(restarted.isEnforced());
        assertEquals(TorPathState.UNKNOWN, restarted.buildFirewallSnapshot(devices, List.of(), List.of()).getState());
    }

    @Test
    void firstHealthyEvaluationAtStartupBecomesActiveImmediately() {
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());
        assertTrue(service.isEnforcedFor("device:112233445566"));
        ArgumentCaptor<Collection<String>> blocked = ArgumentCaptor.forClass(Collection.class);
        verify(dnsServer).setStrictTorBlockedIps(blocked.capture());
        assertTrue(blocked.getValue().isEmpty(), "ACTIVE keeps resolver_tor without blocked REFUSED view");
    }

    @Test
    void firstFailureDegradesFastAndRecoveryRequiresStablePolls() {
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());

        setHealthy(false);
        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());
        assertEquals(0, service.getHealthyConsecutivePolls());
        assertNotNull(service.getOutageSince());

        setHealthy(true);
        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());
        assertEquals(1, service.getHealthyConsecutivePolls());
        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());
        assertEquals(2, service.getHealthyConsecutivePolls());
        // A single failure resets the hysteresis counter.
        setHealthy(false);
        service.evaluateNow();
        assertEquals(0, service.getHealthyConsecutivePolls());
        setHealthy(true);
        service.evaluateNow();
        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());
        assertNull(service.getOutageSince());
        assertTrue(service.isEnforced());
    }

    @Test
    void disableNetworkAndControlTimeoutAndExceptionEnterOutage() {
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());

        when(control.getConf("DisableNetwork")).thenReturn(new TorControlClient.ConfResult(true, true, "1"));
        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());

        setHealthy(true);
        service.evaluateNow();
        service.evaluateNow();
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());

        when(control.getBootstrapPhase()).thenThrow(new IllegalStateException("control timeout"));
        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());

        setHealthy(true);
        service.evaluateNow();
        service.evaluateNow();
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());

        when(control.isCircuitEstablished()).thenReturn(Optional.empty());
        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());
    }

    @Test
    void eventTriggerSchedulesImmediateEvaluationCoalescedAndIgnoresIrrelevantEvents() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Runnable> taskCaptor = ArgumentCaptor.forClass(Runnable.class);
        TorDisturbanceEvent event = new TorDisturbanceEvent(clock.instant(), "NOTICE",
                "CIRCUIT_NOT_ESTABLISHED", "circuit not established", clock.instant());
        service.onTorEvent(event);
        service.onTorEvent(event);
        verify(scheduler, times(1)).execute(taskCaptor.capture());
        taskCaptor.getValue().run();
        verify(control, Mockito.atLeastOnce()).getBootstrapPhase();

        TorDisturbanceEvent irrelevant = new TorDisturbanceEvent(clock.instant(), "DEBUG",
                "INFO", "hello", clock.instant());
        service.onTorEvent(irrelevant);
        verify(scheduler, times(1)).execute(any(Runnable.class));

        TorDisturbanceEvent warn = new TorDisturbanceEvent(clock.instant(), "WARN",
                "BOOTSTRAP", "bootstrap warning", clock.instant());
        service.onTorEvent(warn);
        ArgumentCaptor<Runnable> eventTasks = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler, times(2)).execute(eventTasks.capture());
        eventTasks.getAllValues().get(1).run();

        TorDisturbanceEvent notice = new TorDisturbanceEvent(clock.instant(), "NOTICE",
                "STATUS_CLIENT", "hello", clock.instant());
        service.onTorEvent(notice);
        verify(scheduler, times(3)).execute(any(Runnable.class));
    }

    @Test
    void applyFailureReportsFailureAndRetriesWithBoundedBackoff() {
        setHealthy(false);
        Mockito.doThrow(new IllegalStateException("iptables failed"))
                .when(networkStateMachine).updateFirewall();

        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());
        assertTrue(service.isApplyFailed());
        assertFalse(service.isEnforced());
        assertEquals("apply_failed", service.getLastApplyFailureReason());
        assertEquals(0, service.getGeneration());
        assertEquals(1000L, service.getLastRetryDelayMillis());
        ArgumentCaptor<Long> delayCaptor = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<Runnable> retryCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).schedule(retryCaptor.capture(), delayCaptor.capture(), eq(TimeUnit.MILLISECONDS));
        assertEquals(1000L, delayCaptor.getValue());

        // Second/third/fourth failures escalate backoff 2 s, 4 s, then cap at 5 s.
        retryCaptor.getValue().run();
        assertEquals(2000L, service.getLastRetryDelayMillis());
        retryCaptor.getValue().run();
        assertEquals(4000L, service.getLastRetryDelayMillis());
        retryCaptor.getValue().run();
        assertEquals(5000L, service.getLastRetryDelayMillis());

        // Successful retry applies and clears failure state.
        Mockito.doNothing().when(networkStateMachine).updateFirewall();
        service.reconcileAll("retry_success");
        assertFalse(service.isApplyFailed());
        assertTrue(service.isEnforcedFor("device:112233445566"));
        assertEquals(1, service.getGeneration());
    }

    @Test
    void squidReloadFailureBlocksEnforcementUntilVerified() {
        when(squidConfigController.ensureTorClientAclUpToDate()).thenReturn(false);
        service.evaluateNow();
        assertTrue(service.isApplyFailed());
        assertFalse(service.isEnforcedFor("device:112233445566"));
        assertEquals("squid_acl_reload_failed", service.getLastApplyFailureReason());
        assertEquals(0, service.getGeneration());

        when(squidConfigController.ensureTorClientAclUpToDate()).thenReturn(true);
        service.reconcileAll("retry_success");
        assertFalse(service.isApplyFailed());
        assertTrue(service.isEnforcedFor("device:112233445566"));
        assertEquals(1, service.getGeneration());
    }

    @Test
    void setStrictModePersistsNormalisesResolverAndReconciles() {
        strictDevice.setTorStrictMode(false);
        service.setStrictMode(strictDevice, true);
        assertTrue(strictDevice.isTorStrictMode());
        verify(dnsServer).useTorResolver(strictDevice);
        verify(deviceService).updateDevice(strictDevice);
        verify(networkStateMachine).updateFirewall();
        assertTrue(service.isEnforcedFor("device:112233445566"));

        service.setStrictMode(strictDevice, false);
        assertFalse(strictDevice.isTorStrictMode());
        assertFalse(service.isEnforcedFor("device:112233445566"));
    }

    @Test
    void restoreNormalizesResolverAndRequiresVerifiedTorMapping() {
        assignedResolvers.remove(strictDevice.getId());
        service.reconcileAll("restore");
        verify(dnsServer).useTorResolver(strictDevice);
        assertEquals("tor", assignedResolvers.get(strictDevice.getId()));
        assertTrue(service.isEnforcedFor("device:112233445566"));
        assertTrue(Files.exists(stateFile.getPath()));
    }

    @Test
    void resolverVerificationFailureStaysPendingWithoutEnforced() throws Exception {
        Mockito.doNothing().when(dnsServer).useTorResolver(Mockito.any(Device.class));
        when(dnsServer.getAssignedResolver(anyString())).thenReturn(null);
        TorStrictModeService pending = newService(2, 3);
        pending.reconcileAll("restore");
        assertEquals(TorPathState.UNKNOWN, pending.getState());
        assertFalse(pending.isApplyFailed());
        assertFalse(pending.isEnforcedFor("device:112233445566"));
        assertFalse(pending.isEnforced());
        assertEquals("resolver_not_tor", pending.getLastApplyFailureReason());
        // UNKNOWN is fail-closed even when the resolver cannot be normalized:
        // outage/unknown firewall rules and DNS blocked view/state file go in.
        Mockito.verify(networkStateMachine).updateFirewall();
        assertTrue(lastBlockedIps.contains("192.168.1.50"));
        assertTrue(lastBlockedIps.contains("2a00:1111::50"));
        JsonNode unknownState = new ObjectMapper().readTree(Files.readString(stateFile.getPath()));
        assertEquals("unknown", unknownState.get("torState").asText());
        TorStatusService status = statusFor(pending);
        assertEquals("enforcement_pending", status.getStatus("device:112233445566").strictMode.reason);
        assertFalse(status.getStatus("device:112233445566").strictMode.enforced);

        when(dnsServer.getAssignedResolver(anyString())).thenReturn("tor");
        pending.reconcileAll("retry");
        assertTrue(pending.isEnforcedFor("device:112233445566"));
        assertEquals(null, pending.getLastApplyFailureReason());
    }

    @Test
    void activeToOutageWithResolverVerificationFailureAppliesFailClosedLayersWithoutEnforced() throws Exception {
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());
        assertTrue(service.isEnforcedFor("device:112233445566"));
        assertTrue(lastBlockedIps.isEmpty());

        assignedResolvers.put(strictDevice.getId(), "custom");
        Mockito.doNothing().when(dnsServer).useTorResolver(Mockito.any(Device.class));
        List<TorPathState> firewallStates = new ArrayList<>();
        Mockito.doAnswer(invocation -> {
            firewallStates.add(service.getState());
            return null;
        }).when(networkStateMachine).updateFirewall();

        setHealthy(false);
        service.evaluateNow();

        assertEquals(TorPathState.OUTAGE, service.getState());
        assertEquals(List.of(TorPathState.OUTAGE), firewallStates,
                "outage firewall snapshot must be applied despite resolver failure");
        assertFalse(service.isApplied());
        assertFalse(service.isEnforced());
        assertFalse(service.isEnforcedFor("device:112233445566"));
        assertFalse(service.isApplyFailed());
        assertEquals("resolver_not_tor", service.getLastApplyFailureReason());
        assertTrue(lastBlockedIps.contains("192.168.1.50"));
        assertTrue(lastBlockedIps.contains("2a00:1111::50"));
        JsonNode stateJson = new ObjectMapper().readTree(Files.readString(stateFile.getPath()));
        assertEquals("outage", stateJson.get("torState").asText());
        TorStatusService status = statusFor(service);
        assertEquals("outage", status.getStatus("device:112233445566").strictMode.state);
        assertEquals("enforcement_pending", status.getStatus("device:112233445566").strictMode.reason);
        assertFalse(status.getStatus("device:112233445566").strictMode.enforced);
        Mockito.verify(scheduler).schedule(Mockito.any(Runnable.class), eq(1000L), eq(TimeUnit.MILLISECONDS));
    }

    @Test
    void activeToOutageWithResolverWriteFailureAppliesFailClosedLayersAndReportsFailed() throws Exception {
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());
        assertTrue(service.isEnforcedFor("device:112233445566"));

        assignedResolvers.put(strictDevice.getId(), "custom");
        Mockito.doThrow(new IllegalStateException("redis write failed"))
                .when(dnsServer).useTorResolver(Mockito.any(Device.class));
        List<TorPathState> firewallStates = new ArrayList<>();
        Mockito.doAnswer(invocation -> {
            firewallStates.add(service.getState());
            return null;
        }).when(networkStateMachine).updateFirewall();

        setHealthy(false);
        service.evaluateNow();

        assertEquals(TorPathState.OUTAGE, service.getState());
        assertEquals(List.of(TorPathState.OUTAGE), firewallStates,
                "outage firewall snapshot must be applied despite resolver write failure");
        assertFalse(service.isApplied());
        assertFalse(service.isEnforced());
        assertFalse(service.isEnforcedFor("device:112233445566"));
        assertTrue(service.isApplyFailed());
        assertEquals("apply_failed", service.getLastApplyFailureReason());
        assertTrue(lastBlockedIps.contains("192.168.1.50"));
        assertTrue(lastBlockedIps.contains("2a00:1111::50"));
        JsonNode stateJson = new ObjectMapper().readTree(Files.readString(stateFile.getPath()));
        assertEquals("outage", stateJson.get("torState").asText());
        TorStatusService status = statusFor(service);
        assertEquals("outage", status.getStatus("device:112233445566").strictMode.state);
        assertEquals("enforcement_failed", status.getStatus("device:112233445566").strictMode.reason);
        assertFalse(status.getStatus("device:112233445566").strictMode.enforced);
        Mockito.verify(scheduler).schedule(Mockito.any(Runnable.class), eq(1000L), eq(TimeUnit.MILLISECONDS));
    }

    @Test
    void recoveryFromOutageRequiresResolverNormalizationAndVerification() throws Exception {
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());
        assertTrue(service.isEnforcedFor("device:112233445566"));

        assignedResolvers.put(strictDevice.getId(), "custom");
        Mockito.doNothing().when(dnsServer).useTorResolver(Mockito.any(Device.class));
        setHealthy(false);
        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());
        assertFalse(service.isEnforcedFor("device:112233445566"));

        List<TorPathState> firewallStates = new ArrayList<>();
        Mockito.doAnswer(invocation -> {
            firewallStates.add(service.getState());
            return null;
        }).when(networkStateMachine).updateFirewall();

        setHealthy(true);
        service.evaluateNow();
        service.evaluateNow();
        assertEquals(TorPathState.OUTAGE, service.getState());
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());
        assertFalse(service.isApplied());
        assertFalse(service.isEnforced());
        assertFalse(service.isEnforcedFor("device:112233445566"));
        assertEquals("resolver_not_tor", service.getLastApplyFailureReason());
        assertFalse(firewallStates.contains(TorPathState.ACTIVE),
                "ACTIVE rules must not be applied before resolver verification");
        JsonNode stateJson = new ObjectMapper().readTree(Files.readString(stateFile.getPath()));
        assertEquals("outage", stateJson.get("torState").asText());

        assignedResolvers.put(strictDevice.getId(), "tor");
        service.evaluateNow();
        assertEquals(TorPathState.ACTIVE, service.getState());
        assertTrue(service.isApplied());
        assertTrue(service.isEnforcedFor("device:112233445566"));
        assertEquals(null, service.getLastApplyFailureReason());
        assertEquals(TorPathState.ACTIVE, firewallStates.get(firewallStates.size() - 1));
        assertTrue(lastBlockedIps.isEmpty());
        JsonNode activeState = new ObjectMapper().readTree(Files.readString(stateFile.getPath()));
        assertEquals("active", activeState.get("torState").asText());
    }

    @Test
    void defaultTorResolverWithoutOverrideEnforcesWithoutPendingOrReapplyLoop() {
        when(dnsServer.getDefaultResolver()).thenReturn("tor");
        when(dnsServer.getAssignedResolver(anyString())).thenReturn(null);
        TorStrictModeService defaultTor = newService(2, 3);
        defaultTor.evaluateNow();
        assertFalse(defaultTor.isApplyFailed());
        assertEquals(null, defaultTor.getLastApplyFailureReason());
        assertTrue(defaultTor.isEnforcedFor("device:112233445566"));
        assertEquals("active", defaultTor.getState().token());
        assertEquals(1, defaultTor.getGeneration());
        verify(networkStateMachine, times(1)).updateFirewall();

        // Subsequent polls with the same effective resolver must not re-apply.
        defaultTor.evaluateNow();
        defaultTor.evaluateNow();
        verify(networkStateMachine, times(1)).updateFirewall();
        assertEquals(1, defaultTor.getGeneration());
        assertTrue(defaultTor.isEnforcedFor("device:112233445566"));

        // Restore-style reconcile with default resolver tor and no override works too.
        Mockito.clearInvocations(networkStateMachine);
        TorStrictModeService restored = newService(2, 3);
        restored.reconcileAll("restore");
        verify(networkStateMachine, times(1)).updateFirewall();
        assertTrue(restored.isEnforcedFor("device:112233445566"));
        assertEquals(null, restored.getLastApplyFailureReason());
    }

    @Test
    void resolverResetIsReassertedOnNextEvaluation() {
        service.evaluateNow();
        assertTrue(service.isEnforcedFor("device:112233445566"));
        assignedResolvers.put(strictDevice.getId(), "custom");
        service.evaluateNow();
        verify(dnsServer, Mockito.atLeast(1)).useTorResolver(strictDevice);
        assertEquals("tor", assignedResolvers.get(strictDevice.getId()));
        assertTrue(service.isEnforcedFor("device:112233445566"));
    }

    @Test
    void deviceIpChangeReconcilesFirewallDnsAndStateFile() throws Exception {
        ArgumentCaptor<DeviceService.DeviceChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(DeviceService.DeviceChangeListener.class);
        service.init();
        verify(deviceService).addListener(listenerCaptor.capture());
        setHealthy(false);
        service.evaluateNow();
        assertTrue(lastBlockedIps.contains("192.168.1.50"));
        int before = Mockito.mockingDetails(networkStateMachine).getInvocations().size();
        strictDevice.setIpAddresses(List.of(Ip4Address.parse("192.168.1.50"), Ip4Address.parse("192.168.1.60"),
                Ip6Address.parse("2a00:1111::50"), Ip6Address.parse("2a00:1111::60")));
        listenerCaptor.getValue().onChange(strictDevice);
        assertTrue(Mockito.mockingDetails(networkStateMachine).getInvocations().size() > before);
        assertTrue(lastBlockedIps.contains("192.168.1.60"));
        assertTrue(lastBlockedIps.contains("2a00:1111::60"));
        String json = Files.readString(stateFile.getPath());
        assertTrue(json.contains("192.168.1.60"));
        assertTrue(json.contains("2a00:1111::60"));
    }

    @Test
    void restartWithNoStrictDevicesCleansStaleBlockedListAndStateFile() throws Exception {
        setHealthy(false);
        service.evaluateNow();
        assertFalse(lastBlockedIps.isEmpty());
        assertTrue(Files.readString(stateFile.getPath()).contains("192.168.1.50"));

        // Simulate a failed disable: firewall apply fails before DNS/state cleanup.
        Mockito.doThrow(new IllegalStateException("firewall failed"))
                .when(networkStateMachine).updateFirewall();
        strictDevice.setTorStrictMode(false);
        service.reconcileAll("disable_failed");
        assertFalse(lastBlockedIps.isEmpty());
        assertTrue(Files.readString(stateFile.getPath()).contains("192.168.1.50"));
        Mockito.doNothing().when(networkStateMachine).updateFirewall();

        TorStrictModeService restarted = newService(2, 3);
        restarted.init();
        assertTrue(lastBlockedIps.isEmpty(), "stale DNS blocked list must be cleared on restart");
        JsonNode cleared = new ObjectMapper().readTree(Files.readString(stateFile.getPath()));
        assertEquals(0, cleared.get("strictDevices").size());
    }

    @Test
    void snapshotExcludesGatewayAndEblockerIpsAndMacs() {
        Device gateway = new Device();
        gateway.setId("device:000000000001");
        gateway.setEnabled(true);
        gateway.setUseAnonymizationService(true);
        gateway.setRouteThroughTor(true);
        gateway.setTorStrictMode(true);
        gateway.setIsGateway(true);
        gateway.setIpAddresses(List.of(Ip4Address.parse("192.168.1.1")));
        Device eblocker = new Device();
        eblocker.setId("device:000000000002");
        eblocker.setEnabled(true);
        eblocker.setUseAnonymizationService(true);
        eblocker.setRouteThroughTor(true);
        eblocker.setTorStrictMode(true);
        eblocker.setIsEblocker(true);
        eblocker.setIpAddresses(List.of(Ip4Address.parse("192.168.1.2")));
        TorStrictFirewallSnapshot snapshot = service.buildFirewallSnapshot(
                List.of(strictDevice, gateway, eblocker), List.of("192.168.1.2"), List.of("fe80::2"));
        assertFalse(snapshot.getIp4Addresses().contains("192.168.1.1"));
        assertFalse(snapshot.getIp4Addresses().contains("192.168.1.2"));
        assertFalse(snapshot.getMacAddresses().contains("00:00:00:00:00:01"));
        assertFalse(snapshot.getMacAddresses().contains("00:00:00:00:00:02"));
        assertTrue(snapshot.getIp4Addresses().contains("192.168.1.50"));
    }

    @Test
    void missingEnforcementLayerNeverReportsEnforced() {
        TorStrictModeService noFirewall = new TorStrictModeService(control, deviceService, dnsServer,
                () -> null, () -> squidConfigController, stateFile, pool, new ObjectMapper(), clock,
                2, 3, scheduler);
        noFirewall.evaluateNow();
        assertEquals("firewall_unavailable", noFirewall.getLastApplyFailureReason());
        assertFalse(noFirewall.isEnforcedFor("device:112233445566"));

        TorStrictModeService noDns = new TorStrictModeService(control, deviceService, null,
                () -> networkStateMachine, () -> squidConfigController, stateFile, pool, new ObjectMapper(), clock,
                2, 3, scheduler);
        noDns.evaluateNow();
        assertEquals("dns_unavailable", noDns.getLastApplyFailureReason());
        assertFalse(noDns.isEnforcedFor("device:112233445566"));

        TorStrictModeService noStateFile = new TorStrictModeService(control, deviceService, dnsServer,
                () -> networkStateMachine, () -> squidConfigController, null, pool, new ObjectMapper(), clock,
                2, 3, scheduler);
        noStateFile.evaluateNow();
        assertEquals("state_file_unavailable", noStateFile.getLastApplyFailureReason());
        assertFalse(noStateFile.isEnforcedFor("device:112233445566"));
    }

    @Test
    void reconcileOnStrictSetDisableRemovalAndDeviceDeleteReset() throws Exception {
        service.evaluateNow();
        assertEquals(1, service.getGeneration());
        verify(networkStateMachine, times(1)).updateFirewall();

        strictDevice.setTorStrictMode(false);
        service.reconcileAll("strict_disabled");
        verify(networkStateMachine, times(2)).updateFirewall();
        assertFalse(service.isEnforcedFor("device:112233445566"));
        ArgumentCaptor<Collection<String>> blocked = ArgumentCaptor.forClass(Collection.class);
        verify(dnsServer, Mockito.atLeast(2)).setStrictTorBlockedIps(blocked.capture());
        assertTrue(blocked.getValue().isEmpty());
        JsonNode cleared = new ObjectMapper().readTree(Files.readString(stateFile.getPath()));
        assertEquals(0, cleared.get("strictDevices").size());

        // Device delete/reset listeners trigger reconcile.
        ArgumentCaptor<DeviceService.DeviceChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(DeviceService.DeviceChangeListener.class);
        service.init();
        verify(deviceService).addListener(listenerCaptor.capture());
        strictDevice.setTorStrictMode(true);
        service.evaluateNow();
        int before = Mockito.mockingDetails(networkStateMachine).getInvocations().size();
        listenerCaptor.getValue().onDelete(strictDevice);
        assertTrue(Mockito.mockingDetails(networkStateMachine).getInvocations().size() > before);
    }

    @Test
    void shutdownStopsSchedulerAndFlushesStateWithoutRemovingRules() {
        TorStrictModeService fresh = newService(2, 3);
        fresh.init();
        assertEquals(1, scheduledFutures.size());
        service.evaluateNow();
        Mockito.clearInvocations(networkStateMachine);
        fresh.shutdown();
        verify(scheduledFutures.get(0)).cancel(false);
        verify(networkStateMachine, never()).updateFirewall();
    }

    @Test
    void configClampsAndDefaults() {
        assertEquals(2L, TorStrictModeService.clampPollSeconds(0));
        assertEquals(1L, TorStrictModeService.clampPollSeconds(-5));
        assertEquals(1L, TorStrictModeService.clampPollSeconds(1));
        assertEquals(10L, TorStrictModeService.clampPollSeconds(99));
        assertEquals(3L, TorStrictModeService.clampRecoveryStablePolls(0));
        assertEquals(1L, TorStrictModeService.clampRecoveryStablePolls(0 - 1));
        assertEquals(10L, TorStrictModeService.clampRecoveryStablePolls(11));
        TorStrictModeService clamped = newService(99, 0);
        assertEquals(10L, clamped.getPollSeconds());
        assertEquals(3L, clamped.getRecoveryStablePolls());
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
