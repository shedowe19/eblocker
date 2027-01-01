package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.developer.DeveloperDnsQueryService;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DoctorCommandToolRunnerTest {

    private static final Set<String> DEVICES = Set.of("device-1");
    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private MutableClock clock;
    private DiagnosticRunStore store;
    private DiagnosticAuditStore auditStore;
    private DiagnosticRunService runService;
    private DeviceService deviceService;
    private DeveloperModeService modeService;
    private DiagnosticToolRegistry registry;
    private AnalysisWindow analysisWindow;
    private DeveloperPrivilegedService privilegedService;
    private DeveloperDnsQueryService dnsQueryService;
    private ExecutorService executor;
    private DoctorCommandToolRunner runner;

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
    void setUp() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
        clock = new MutableClock(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        store = new DiagnosticRunStore(pool, mapper);
        auditStore = new DiagnosticAuditStore(pool, mapper, clock, 200, 86400L);
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation ->
                DEVICES.contains(invocation.getArgument(0)) ? new Device() : null);
        modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenReturn(true);
        doAnswer(invocation -> null).when(modeService).addTeardownListener(any(Runnable.class));
        registry = new DiagnosticToolRegistry();
        analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        DiagnosticRunService service = new DiagnosticRunService(registry, store, analysisWindow,
                deviceService, modeService, new DiagnosticRunAuditLog(), auditStore, null, clock,
                3600L, 2, 30L, 20, 120L, mock(java.util.concurrent.ScheduledExecutorService.class));
        this.runService = service;
        privilegedService = mock(DeveloperPrivilegedService.class);
        dnsQueryService = mock(DeveloperDnsQueryService.class);
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "doctor-command-test");
            thread.setDaemon(true);
            return thread;
        });
        runner = new DoctorCommandToolRunner(runService, privilegedService, dnsQueryService, executor, clock);
        runService.registerRunner(DiagnosticToolRegistry.PING, runner);
        runService.registerRunner(DiagnosticToolRegistry.TRACEROUTE, runner);
        runService.registerRunner(DiagnosticToolRegistry.DNS_QUERY, runner);
    }

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdownNow();
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void pingCompletesWithBoundedOutputAndContentFreeAudit() throws Exception {
        String output = "PING example.com 1.2.3.4\n64 bytes from 1.2.3.4\n";
        when(privilegedService.runDiagControlled(eq("ping"), eq("example.com"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult(output, 0, false, false));

        DiagnosticRun run = start("PING", null, Map.of("host", "example.com"),
                new DiagnosticRunOrigin("statistics:dns", "/developer?tab=statistics&view=dns&preset=1h&returnTo=%2Fdeveloper%3Ftab%3Dstatistics"));
        DiagnosticRun finished = awaitTerminal(run.getId());

        assertEquals(DiagnosticRunState.COMPLETED, finished.getState());
        assertEquals("available", finished.getAvailability());
        assertEquals(Boolean.TRUE, finished.getResultAvailable());
        assertEquals(Boolean.TRUE, finished.getAbortSupported());
        assertEquals(Boolean.TRUE, finished.getCancelSupported());
        assertEquals("TOOL_OUTPUT", finished.getResultType());
        assertEquals("ping", finished.getResult().get("kind"));
        assertEquals("example.com", finished.getResult().get("host"));
        assertEquals(output, finished.getResult().get("output"));
        assertEquals(Boolean.TRUE, finished.getResult().get("success"));
        assertEquals(Boolean.TRUE, finished.getResult().get("abortSupported"));
        assertEquals(Boolean.FALSE, finished.getResult().get("aborted"));
        assertEquals(0, finished.getResult().get("exitCode"));
        assertEquals("statistics:dns", finished.getOrigin().getView());
        assertTrue(finished.getOrigin().getUrl().contains("returnTo="));

        List<DiagnosticAuditEntry> audit = auditStore.list(20);
        assertTrue(audit.stream().anyMatch(e -> "START".equals(e.getAction())));
        assertTrue(audit.stream().anyMatch(e -> "END".equals(e.getAction())));
        String auditJson = new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(audit);
        assertFalse(auditJson.contains("example.com"), auditJson);
        assertFalse(auditJson.contains("64 bytes"), auditJson);
        assertFalse(auditJson.contains("statistics"), auditJson);
    }

    @Test
    void timeoutFailsWithStableTimeoutErrorAndKeepsPartialOutput() throws Exception {
        when(privilegedService.runDiagControlled(eq("traceroute"), eq("192.168.1.1"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult(" 1  192.168.1.1\n", -1, true, false));

        DiagnosticRun run = start("TRACEROUTE", null, Map.of("host", "192.168.1.1"), null);
        DiagnosticRun failed = awaitTerminal(run.getId());

        assertEquals(DiagnosticRunState.FAILED, failed.getState());
        assertEquals(DiagnosticRunService.ERROR_TIMEOUT, failed.getError());
        assertEquals(Boolean.TRUE, failed.getResult().get("timedOut"));
        assertEquals(Boolean.FALSE, failed.getResult().get("success"));
        assertEquals(" 1  192.168.1.1\n", failed.getResult().get("output"));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "FAILED".equals(e.getAction())));
    }

    @Test
    void endDuringCompletionRaceKeepsConsistentAbortedOutcome() throws Exception {
        CountDownLatch completeEntered = new CountDownLatch(1);
        CountDownLatch releaseComplete = new CountDownLatch(1);
        DiagnosticRunService racingService = new DiagnosticRunService(registry, store, analysisWindow,
                deviceService, modeService, new DiagnosticRunAuditLog(), auditStore, null, clock,
                3600L, 2, 30L, 20, 120L, mock(java.util.concurrent.ScheduledExecutorService.class)) {
            @Override
            public DiagnosticRun completeRunAsync(String id, Map<String, Object> result,
                                                  Map<String, String> links) {
                completeEntered.countDown();
                awaitLatch(releaseComplete);
                return super.completeRunAsync(id, result, links);
            }

            @Override
            public DiagnosticRun failRunAsync(String id, String errorKey, Map<String, Object> result,
                                              Map<String, String> links) {
                completeEntered.countDown();
                awaitLatch(releaseComplete);
                return super.failRunAsync(id, errorKey, result, links);
            }
        };
        when(privilegedService.runDiagControlled(eq("ping"), eq("race.example"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult("done\n", 0, false, false));
        ExecutorService raceExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "doctor-command-race-test");
            thread.setDaemon(true);
            return thread;
        });
        try {
            racingService.registerRunner(DiagnosticToolRegistry.PING,
                    new DoctorCommandToolRunner(racingService, privilegedService, dnsQueryService,
                            raceExecutor, clock));
            DiagnosticRun started = racingService.startRun(new DiagnosticRunRequest("PING", null,
                    Map.of("host", "race.example"), null), DiagnosticActor.adminconsole());
            assertTrue(completeEntered.await(5, TimeUnit.SECONDS));
            DiagnosticRun ended = racingService.endRun(started.getId(), DiagnosticActor.adminconsole());
            assertEquals(DiagnosticRunState.COMPLETED, ended.getState());
            assertEquals(Boolean.TRUE, ended.getResult().get("aborted"));
            assertEquals("end", ended.getResult().get("abortReason"));
            releaseComplete.countDown();

            DiagnosticRun finalRun = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline) {
                DiagnosticRun current = racingService.getRun(started.getId());
                if (current.getResult() != null
                        && Boolean.TRUE.equals(current.getResult().get("aborted"))
                        && Boolean.FALSE.equals(current.getResult().get("success"))
                        && current.getResult().containsKey("output")) {
                    finalRun = current;
                    break;
                }
                Thread.sleep(5);
            }
            assertNotNull(finalRun, "completion race result did not reconcile");
            assertEquals(DiagnosticRunState.COMPLETED, finalRun.getState());
            assertEquals("done\n", finalRun.getResult().get("output"));
            assertEquals(Boolean.TRUE, finalRun.getResult().get("aborted"));
            assertEquals(Boolean.FALSE, finalRun.getResult().get("success"));
            assertEquals("end", finalRun.getResult().get("abortReason"));
            assertEquals(Boolean.FALSE, finalRun.getResult().get("abortUnavailable"));
        } finally {
            releaseComplete.countDown();
            raceExecutor.shutdownNow();
        }
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void exit124BeforeJavaTimeoutMapsToTimeoutFailureWithPartialOutput() throws Exception {
        when(privilegedService.runDiagControlled(eq("ping"), eq("timeout124.example"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult("partial-124\n", 124, false, false));
        DiagnosticRun run = awaitTerminal(start("PING", null,
                Map.of("host", "timeout124.example"), null).getId());
        assertEquals(DiagnosticRunState.FAILED, run.getState());
        assertEquals(DiagnosticRunService.ERROR_TIMEOUT, run.getError());
        assertEquals(Boolean.TRUE, run.getResult().get("timedOut"));
        assertEquals(Boolean.FALSE, run.getResult().get("success"));
        assertEquals(124, run.getResult().get("exitCode"));
        assertEquals("partial-124\n", run.getResult().get("output"));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "FAILED".equals(e.getAction())));
    }

    @Test
    void nonZeroExitWithoutOutputFailsAndTruncatesOversizedOutput() throws Exception {
        when(privilegedService.runDiagControlled(eq("ping"), eq("empty.example"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult("", 2, false, false));
        DiagnosticRun empty = awaitTerminal(start("PING", null, Map.of("host", "empty.example"), null).getId());
        assertEquals(DiagnosticRunState.FAILED, empty.getState());
        assertEquals(DiagnosticRunService.ERROR_FAILED, empty.getError());

        String big = "x".repeat(DoctorCommandToolRunner.MAX_OUTPUT_CHARS + 500);
        when(privilegedService.runDiagControlled(eq("ping"), eq("large.example"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult(big, 0, false, true));
        DiagnosticRun large = awaitTerminal(start("PING", null, Map.of("host", "large.example"), null).getId());
        assertEquals(DiagnosticRunState.COMPLETED, large.getState());
        assertEquals(Boolean.TRUE, large.getResult().get("truncated"));
        assertEquals(DoctorCommandToolRunner.MAX_OUTPUT_CHARS,
                ((String) large.getResult().get("output")).length());
    }

    @Test
    void nonZeroExitWithOutputIsCompletedWithStatusFlag() throws Exception {
        when(privilegedService.runDiagControlled(eq("ping"), eq("down.example"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult("no reply\n", 1, false, false));
        DiagnosticRun run = awaitTerminal(start("PING", null, Map.of("host", "down.example"), null).getId());
        assertEquals(DiagnosticRunState.COMPLETED, run.getState());
        assertEquals(Boolean.FALSE, run.getResult().get("success"));
        assertEquals(1, run.getResult().get("exitCode"));
    }

    @Test
    void effectiveRunDurationIsPassedAsTimeoutBudget() throws Exception {
        when(privilegedService.runDiagControlled(eq("ping"), eq("budget.example"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult("ok\n", 0, false, false));
        awaitTerminal(start("PING", null, Map.of("host", "budget.example", "durationSeconds", 5), null).getId());
        ArgumentCaptor<Long> timeout = ArgumentCaptor.forClass(Long.class);
        verify(privilegedService).runDiagControlled(eq("ping"), eq("budget.example"), timeout.capture(), any());
        assertEquals(5L, timeout.getValue());

        when(privilegedService.runDiagControlled(eq("traceroute"), eq("budget.example"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult("ok\n", 0, false, false));
        awaitTerminal(start("TRACEROUTE", null, Map.of("host", "budget.example"), null).getId());
        ArgumentCaptor<Long> tracerouteTimeout = ArgumentCaptor.forClass(Long.class);
        verify(privilegedService).runDiagControlled(eq("traceroute"), eq("budget.example"), tracerouteTimeout.capture(), any());
        assertEquals(60L, tracerouteTimeout.getValue());
    }

    @Test
    void cancelAbortsProcessAndKeepsPartialResultWithAbortSupportedMarker() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Process process = mock(Process.class);
        when(process.descendants()).thenReturn(java.util.stream.Stream.empty());
        when(privilegedService.runDiagControlled(eq("ping"), eq("slow.example"), anyLong(), any()))
                .thenAnswer(invocation -> {
                    java.util.function.Consumer<Process> observer = invocation.getArgument(3);
                    observer.accept(process);
                    entered.countDown();
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                    return new DeveloperPrivilegedService.DiagResult("partial\n", 143, false, false);
                });
        DiagnosticRun run = start("PING", null, Map.of("host", "slow.example"), null);
        assertTrue(entered.await(5, TimeUnit.SECONDS));

        DiagnosticRun cancelled = runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
        assertEquals(Boolean.TRUE, cancelled.getResult().get("aborted"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("abortSupported"));
        assertEquals("cancel", cancelled.getResult().get("abortReason"));
        verify(process).destroyForcibly();
        release.countDown();

        DiagnosticRun withOutput = awaitResult(run.getId(), "output");
        assertEquals(DiagnosticRunState.CANCELLED, withOutput.getState());
        assertEquals("partial\n", withOutput.getResult().get("output"));
        assertEquals(Boolean.TRUE, withOutput.getResult().get("aborted"));
        assertEquals("cancel", withOutput.getResult().get("abortReason"));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "CANCEL".equals(e.getAction())));
    }

    @Test
    void endAndExpireAbortCommandsAndKeepLifecycleState() throws Exception {
        CountDownLatch endEntered = new CountDownLatch(1);
        CountDownLatch endRelease = new CountDownLatch(1);
        when(privilegedService.runDiagControlled(eq("ping"), eq("end.example"), anyLong(), any()))
                .thenAnswer(invocation -> {
                    endEntered.countDown();
                    assertTrue(endRelease.await(5, TimeUnit.SECONDS));
                    return new DeveloperPrivilegedService.DiagResult("ended\n", 143, false, false);
                });
        DiagnosticRun run = start("PING", null, Map.of("host", "end.example"), null);
        assertTrue(endEntered.await(5, TimeUnit.SECONDS));
        DiagnosticRun ended = runService.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.COMPLETED, ended.getState());
        assertEquals(Boolean.TRUE, ended.getResult().get("aborted"));
        assertEquals("end", ended.getResult().get("abortReason"));
        endRelease.countDown();
        awaitResult(run.getId(), "output");

        CountDownLatch expireEntered = new CountDownLatch(1);
        CountDownLatch expireRelease = new CountDownLatch(1);
        when(privilegedService.runDiagControlled(eq("ping"), eq("expire.example"), anyLong(), any()))
                .thenAnswer(invocation -> {
                    expireEntered.countDown();
                    assertTrue(expireRelease.await(5, TimeUnit.SECONDS));
                    return new DeveloperPrivilegedService.DiagResult("late\n", 143, false, false);
                });
        DiagnosticRun expiring = start("PING", null, Map.of("host", "expire.example", "durationSeconds", 2), null);
        assertTrue(expireEntered.await(5, TimeUnit.SECONDS));
        clock.advanceSeconds(3);
        DiagnosticRun expired = runService.getRun(expiring.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expired.getState());
        assertEquals("expire", expired.getResult().get("abortReason"));
        expireRelease.countDown();
        awaitResult(expiring.getId(), "output");
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "EXPIRE".equals(e.getAction())));
    }

    @Test
    void dnsQueryCompletesAndReportsAbortUnavailableWhenCancelled() throws Exception {
        when(dnsQueryService.query("example.com", "AAAA"))
                .thenReturn("example.com. 300 IN AAAA 2001:db8::1\n");
        DiagnosticRun run = awaitTerminal(start("DNS_QUERY", "device-1",
                Map.of("name", "example.com", "type", "aaaa"), null).getId());
        assertEquals(DiagnosticRunState.COMPLETED, run.getState());
        assertEquals("dns", run.getResult().get("kind"));
        assertEquals("example.com", run.getResult().get("name"));
        assertEquals("AAAA", run.getResult().get("type"));
        assertEquals("example.com. 300 IN AAAA 2001:db8::1\n", run.getResult().get("output"));
        assertEquals(Boolean.FALSE, run.getResult().get("abortSupported"));
        assertEquals(Boolean.FALSE, run.getResult().get("abortUnavailable"));
        assertEquals(Boolean.TRUE, run.getResult().get("success"));
        assertEquals("device-1", run.getDeviceId());

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(dnsQueryService.query("blocked.example", "A")).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return "blocked.example. 60 IN A 203.0.113.10\n";
        });
        DiagnosticRun blocked = start("DNS_QUERY", null, Map.of("name", "blocked.example"), null);
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        DiagnosticRun cancelled = runService.cancelRun(blocked.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
        assertEquals(Boolean.TRUE, cancelled.getResult().get("abortUnavailable"));
        assertEquals(Boolean.FALSE, cancelled.getResult().get("abortSupported"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("aborted"));
        assertEquals(Boolean.FALSE, cancelled.getResult().get("success"));
        assertEquals(DoctorCommandToolRunner.ABORT_UNAVAILABLE_MESSAGE_KEY,
                cancelled.getResult().get("abortMessageKey"));
        release.countDown();
        DiagnosticRun attached = awaitResult(blocked.getId(), "output");
        assertEquals(DiagnosticRunState.CANCELLED, attached.getState());
        assertEquals("blocked.example. 60 IN A 203.0.113.10\n", attached.getResult().get("output"));
        assertEquals(Boolean.TRUE, attached.getResult().get("abortUnavailable"));
        assertEquals(Boolean.TRUE, attached.getResult().get("aborted"));
        assertEquals(Boolean.FALSE, attached.getResult().get("success"));
    }

    @Test
    void rejectsMissingAndInjectionStyleTargetsBeforeCreatingRuns() {
        String[][] invalid = {
                { "PING", "{}" },
                { "PING", "{\"host\":\"\"}" },
                { "PING", "{\"host\":\"x; id\"}" },
                { "PING", "{\"host\":\"-f\"}" },
                { "PING", "{\"host\":\"bad_host\"}" },
                { "PING", "{\"host\":\"a".concat("a".repeat(254)).concat("\"}") },
                { "TRACEROUTE", "{}" },
                { "TRACEROUTE", "{\"host\":\"$(id)\"}" },
                { "DNS_QUERY", "{}" },
                { "DNS_QUERY", "{\"name\":\"bad name\"}" },
                { "DNS_QUERY", "{\"name\":\"example.com\",\"type\":\"SOA\"}" },
                { "DNS_QUERY", "{\"name\":\"example.com\",\"type\":\"A;id\"}" },
                { "DNS_QUERY", "{\"name\":\"example.com\",\"host\":\"other\"}" },
                { "PING", "{\"host\":\"example.com\",\"profile\":\"SHORT\"}" }
        };
        for (String[] entry : invalid) {
            DiagnosticRunRequest request = new DiagnosticRunRequest(entry[0], null,
                    parseParams(entry[1]), null);
            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> runService.startRun(request, DiagnosticActor.adminconsole()), entry[0] + entry[1]);
            assertEquals(DiagnosticRunService.ERROR_INVALID_PARAMS, exception.getMessage());
        }
        assertTrue(store.findAll().isEmpty());
        assertTrue(auditStore.list(20).isEmpty());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseParams(String json) {
        try {
            return new ObjectMapper().readValue(json, Map.class);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private DiagnosticRun start(String tool, String deviceId, Map<String, Object> params,
                                DiagnosticRunOrigin origin) {
        return runService.startRun(new DiagnosticRunRequest(tool, deviceId, params, origin),
                DiagnosticActor.adminconsole());
    }

    private DiagnosticRun awaitTerminal(String runId) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            DiagnosticRun run = runService.getRun(runId);
            if (run.getState().isTerminal()) {
                return run;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("run did not finish: " + runService.getRun(runId).getState());
    }

    private DiagnosticRun awaitResult(String runId, String key) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            DiagnosticRun run = runService.getRun(runId);
            if (run.getResult() != null && run.getResult().containsKey(key)) {
                return run;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("result " + key + " was not attached");
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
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
            return instant;
        }
    }
}
