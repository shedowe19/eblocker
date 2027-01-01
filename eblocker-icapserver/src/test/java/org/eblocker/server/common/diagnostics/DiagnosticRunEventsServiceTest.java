package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventStage;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DiagnosticRunEventsServiceTest {

    private static final Set<String> DEVICES = Set.of("device-1", "device-2");
    private static final long TTL = 3600L;

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private ObjectMapper mapper;
    private MutableClock clock;
    private DiagnosticRunStore store;
    private DiagnosticAuditStore auditStore;
    private DeviceService deviceService;
    private DeveloperModeService modeService;
    private AtomicBoolean developerModeActive;
    private AtomicReference<Runnable> teardownListener;
    private DiagnosticToolRegistry registry;
    private AnalysisWindow analysisWindow;
    private ScheduledExecutorService scheduler;
    private ExecutorService recorderExecutor;
    private DeviceEventRecorder recorder;
    private DiagnosticRunService service;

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
        mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        store = new DiagnosticRunStore(pool, mapper);
        auditStore = new DiagnosticAuditStore(pool, mapper, clock, 200, 86400L);
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(inv ->
                DEVICES.contains(inv.getArgument(0)) ? new Device() : null);
        developerModeActive = new AtomicBoolean(true);
        modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenAnswer(inv -> developerModeActive.get());
        teardownListener = new AtomicReference<>();
        doAnswer(inv -> {
            teardownListener.set(inv.getArgument(0));
            return null;
        }).when(modeService).addTeardownListener(any(Runnable.class));
        registry = new DiagnosticToolRegistry();
        analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        scheduler = mock(ScheduledExecutorService.class);
        recorderExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "diagnostic-events-service-test");
            t.setDaemon(true);
            return t;
        });
        createService();
    }

    private void createService() {
        recorder = new DeviceEventRecorder(store, mapper, clock, recorderExecutor, 5000, 2097152L, 500, 120L);
        service = new DiagnosticRunService(registry, store, analysisWindow, deviceService, modeService,
                new DiagnosticRunAuditLog(), auditStore, recorder, clock, TTL, 2, 30L, 20, 120L, scheduler);
    }

    @AfterEach
    void tearDown() {
        if (recorder != null) {
            recorder.shutdown();
        }
        if (recorderExecutor != null) {
            recorderExecutor.shutdownNow();
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void endRunSyncsProgressPersistsEventsWithTtlAndAllowsMarkerAfterEnd() {
        DiagnosticRun run = service.startRun(new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null, null),
                DiagnosticActor.adminconsole());
        assertTrue(recorder.isCapturingDevice("device-1"));
        recorder.recordDnsQuery("device-1", "example.com", "A", "test");
        recorder.recordDnsQuery("device-1", "example.com", "AAAA", "test");
        recorder.recordDnsQuery("device-2", "other.example", "A", "test");
        assertEquals(2, service.getRun(run.getId()).getProgress().getEvents());

        DiagnosticRun ended = service.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.COMPLETED, ended.getState());
        assertEquals(2, ended.getProgress().getEvents());
        assertEquals(0, ended.getProgress().getDropped());
        assertFalse(recorder.isCapturingDevice("device-1"));
        assertEquals(2, store.eventCount(run.getId()));
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.pttl(DiagnosticRunStore.eventsKey(run.getId()));
            assertTrue(ttl > 0 && ttl <= TTL * 1000L, "unexpected event list ttl " + ttl);
        }
        DiagnosticEventsResponse events = service.listEvents(run.getId(),
                new DiagnosticEventQuery(0, null, null, 100));
        assertEquals(2, events.getEvents().size());
        assertEquals(0, events.getDropped());
        assertEquals("not_instrumented", events.getAvailability().stream()
                .filter(a -> a.getStage() == DeviceEventStage.QUIC)
                .findFirst().orElseThrow().getAvailability().getValue());

        DiagnosticMarkerRequest markerRequest = new DiagnosticMarkerRequest(clock.instant().toString(), null);
        service.addMarker(run.getId(), markerRequest, DiagnosticActor.adminconsole());
        DiagnosticEventsResponse withMarker = service.listEvents(run.getId(),
                new DiagnosticEventQuery(0, null, null, 100));
        assertEquals(3, withMarker.getEvents().size());
        assertEquals(DeviceEventStage.PLAYBACK_MARKER, withMarker.getEvents().get(2).getStage());
        assertEquals(3, service.getRun(run.getId()).getProgress().getEvents());

        try (Jedis jedis = pool.getResource()) {
            jedis.set("unrelated:key", "keep");
        }
        clock.advanceSeconds(TTL + 10);
        assertThrows(NotFoundException.class, () -> service.listEvents(run.getId(),
                new DiagnosticEventQuery(0, null, null, 100)));
        assertNull(recorder.getProgress(run.getId()));
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get(DiagnosticRunStore.eventsKey(run.getId())));
            assertEquals("keep", jedis.get("unrelated:key"));
        }
    }

    @Test
    void expiryReleasesBufferButRetainsPersistedEventsUntilRunTtlRemoval() {
        DiagnosticRun run = service.startRun(new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null, null),
                DiagnosticActor.adminconsole());
        recorder.recordDnsQuery("device-1", "example.com", "A", "test");
        recorder.recordAbort("device-1", "example.com", "timeout", "test");

        clock.advanceSeconds(601);
        DiagnosticEventsResponse afterEndsAt = service.listEvents(run.getId(),
                new DiagnosticEventQuery(0, null, null, 100));
        assertEquals(2, afterEndsAt.getEvents().size());
        DiagnosticRun expired = service.getRun(run.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expired.getState());
        assertEquals(2, expired.getProgress().getEvents());
        assertFalse(recorder.isCapturingDevice("device-1"));
        assertEquals(2, store.eventCount(run.getId()));
        assertEquals(1, store.listEventJson(run.getId()).stream().map(this::stageOf)
                .filter("ABORT"::equals).count());

        clock.advanceSeconds(TTL + 1);
        assertThrows(NotFoundException.class, () -> service.listEvents(run.getId(),
                new DiagnosticEventQuery(0, null, null, 100)));
        assertTrue(store.listEventJson(run.getId()).isEmpty());
        assertNull(recorder.getProgress(run.getId()));
    }

    @Test
    void developerModeDeactivationCancelsRunClearsBuffersAndOnlyDeletesAnalysisKeys() throws Exception {
        DiagnosticRun run = service.startRun(new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null, null),
                DiagnosticActor.adminconsole());
        recorder.recordDnsQuery("device-1", "example.com", "A", "test");
        recorder.recordDnsQuery("device-1", "example.com", "A", "test");
        try (Jedis jedis = pool.getResource()) {
            jedis.set("unrelated:key", "keep");
            jedis.set("recording:analysis:key", "keep");
        }
        developerModeActive.set(false);
        Runnable teardown = teardownListener.get();
        assertNotNull(teardown);
        teardown.run();

        assertFalse(recorder.isCapturingDevice("device-1"));
        assertNull(recorder.getProgress(run.getId()));
        recorder.flush();
        Thread.sleep(50);
        try (Jedis jedis = pool.getResource()) {
            Set<String> keys = jedis.keys("analysis:*");
            assertTrue(keys.isEmpty(), "analysis keys left: " + keys);
            assertEquals("keep", jedis.get("unrelated:key"));
            assertEquals("keep", jedis.get("recording:analysis:key"));
        }
    }

    @Test
    void startupRecoveryMarksInterruptedRetainsEventsAndPurgesOrphanSubKeys() {
        DiagnosticRun active = new DiagnosticRun();
        active.setId("run-000000000000000000000001");
        active.setTool("DEVICE_ANALYSIS");
        active.setDeviceId("device-1");
        active.setState(DiagnosticRunState.RUNNING);
        active.setStartedAt(clock.instant());
        active.setEndsAt(clock.instant().plusSeconds(600));
        active.setExpiresAt(clock.instant().plusSeconds(4200));
        active.setProgress(new DiagnosticRunProgress(1, 0));
        store.save(active);
        try (Jedis jedis = pool.getResource()) {
            jedis.rpush(DiagnosticRunStore.eventsKey(active.getId()),
                    "{\"v\":1,\"seq\":1,\"ts\":\"2026-12-31T09:00:00Z\",\"runId\":\"run-000000000000000000000001\","
                            + "\"deviceId\":\"device-1\",\"stage\":\"DNS_QUERY\",\"domain\":\"example.com\","
                            + "\"source\":\"test\",\"availability\":\"measured\"}");
            jedis.set("analysis:run:run-orphan:events", "[]");
            jedis.set("analysis:run:run-orphan:markers", "[]");
            jedis.rpush("analysis:audit", "[]");
            jedis.set("unrelated:key", "keep");
        }

        service.recoverInterruptedRuns();

        DiagnosticRun recovered = store.find(active.getId()).orElseThrow();
        assertEquals(DiagnosticRunState.INTERRUPTED, recovered.getState());
        assertEquals(1, store.eventCount(active.getId()));
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:run-orphan:events"));
            assertNull(jedis.get("analysis:run:run-orphan:markers"));
            assertEquals("keep", jedis.get("unrelated:key"));
        }
        DiagnosticEventsResponse events = service.listEvents(active.getId(),
                new DiagnosticEventQuery(0, null, null, 100));
        assertEquals(1, events.getEvents().size());
    }

    private String stageOf(String json) {
        try {
            return mapper.readTree(json).get("stage").asText();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advanceSeconds(long seconds) {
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
