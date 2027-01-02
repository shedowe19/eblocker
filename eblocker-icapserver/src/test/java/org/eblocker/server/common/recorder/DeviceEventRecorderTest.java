package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunMarker;
import org.eblocker.server.common.diagnostics.DiagnosticRunProgress;
import org.eblocker.server.common.diagnostics.DiagnosticRunState;
import org.eblocker.server.common.diagnostics.DiagnosticRunStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class DeviceEventRecorderTest {

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private ObjectMapper mapper;
    private DiagnosticRunStore store;
    private MutableClock clock;
    private ExecutorService executor;
    private DeviceEventRecorder recorder;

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
        mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        store = new DiagnosticRunStore(pool, mapper);
        clock = new MutableClock(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(store, mapper, clock, executor, 5000, 2097152L, 500, 120L);
    }

    @AfterEach
    void tearDown() {
        if (recorder != null) {
            recorder.shutdown();
        }
        if (executor != null) {
            executor.shutdownNow();
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    private DeviceEventRecorder smallRecorder(int maxEvents, long maxBytes, int preRollMax) {
        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-small-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(store, mapper, clock, executor, maxEvents, maxBytes, preRollMax, 120L);
        return recorder;
    }

    private static DiagnosticRun run(String id, String deviceId, DiagnosticRunState state, Instant startedAt) {
        DiagnosticRun run = new DiagnosticRun();
        run.setId(id);
        run.setTool("DEVICE_ANALYSIS");
        run.setDeviceId(deviceId);
        run.setState(state);
        run.setStartedAt(startedAt);
        run.setEndsAt(startedAt.plusSeconds(600));
        run.setExpiresAt(startedAt.plusSeconds(600 + 3600));
        run.setProgress(new DiagnosticRunProgress(0, 0));
        return run;
    }

    @Test
    void ringDropsOldestByCountAndReportsDroppedMarkerProgressAndRedisList() {
        smallRecorder(3, 2097152L, 500);
        DiagnosticRun run = run("run-000000000000000000000001", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        for (int i = 0; i < 5; i++) {
            recorder.recordDnsQuery("device-1", "example.com", "A", "test");
        }
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(List.of(3L, 4L, 5L),
                result.getEvents().stream().map(DeviceEvent::getSeq).collect(Collectors.toList()));
        assertEquals(2, result.getDropped());
        assertTrue(result.getAvailability().stream().anyMatch(a ->
                a.getStage() == DeviceEventStage.SYSTEM
                        && a.getAvailability() == DeviceEventAvailability.DROPPED
                        && Integer.valueOf(2).equals(a.getCount())));
        DiagnosticRunProgress progress = recorder.getProgress(run.getId());
        assertEquals(3, progress.getEvents());
        assertEquals(2, progress.getDropped());

        recorder.flush();
        List<String> raw = store.listEventJson(run.getId());
        assertEquals(3, raw.size());
        assertEquals(List.of(3L, 4L, 5L), raw.stream().map(this::seqOf).collect(Collectors.toList()));
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.pttl(DiagnosticRunStore.eventsKey(run.getId()));
            assertTrue(ttl > 0 && ttl <= 3600_000L + 600_000L, "unexpected ttl " + ttl);
        }
    }

    @Test
    void ringDropsOldestByByteCapNeverExceedingCap() throws Exception {
        smallRecorder(5000, 900L, 500);
        DiagnosticRun run = run("run-000000000000000000000002", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        for (int i = 0; i < 20; i++) {
            recorder.recordFilterDecision("device-1", "tracker.example", "blocked", "pattern",
                    "||tracker.example^", 7, "Ads list", 3, "10.0.0.1", "test");
        }
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 100);
        assertTrue(result.getEvents().size() < 20, "byte cap should drop events");
        assertTrue(result.getDropped() > 0);
        assertTrue(result.getEvents().size() > 0);
        int totalBytes = 0;
        for (DeviceEvent event : result.getEvents()) {
            totalBytes += mapper.writeValueAsString(event).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        }
        assertTrue(totalBytes <= 900, "retained bytes " + totalBytes + " exceed cap");
        long lastSeq = result.getEvents().get(result.getEvents().size() - 1).getSeq();
        assertEquals(20L, lastSeq);
        assertEquals(20, result.getEvents().size() + result.getDropped());
    }

    @Test
    void eventsBeforeRunStartAreIgnoredAndCaptureIsPerActiveDevice() {
        DiagnosticRun run = run("run-000000000000000000000003", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        assertFalse(recorder.isCapturingDevice("device-1"));
        recorder.recordDnsQuery("device-1", "before-start.example", "A", "test");
        assertEquals(0, recorder.queryEvents(run, 0, null, null, 10).getEvents().size());

        recorder.onRunStarted(run);
        assertTrue(recorder.isCapturingDevice("device-1"));
        assertFalse(recorder.isCapturingDevice("device-2"));
        recorder.recordDnsQuery("device-1", "one.example", "A", "test");
        recorder.recordDnsQuery("device-2", "unrelated.example", "A", "test");
        recorder.recordDnsQuery("device-1", "two.example", "A", "test");
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 10);
        assertEquals(2, result.getEvents().size());
        assertEquals(List.of(1L, 2L), result.getEvents().stream().map(DeviceEvent::getSeq).collect(Collectors.toList()));
        assertEquals("one.example", result.getEvents().get(0).getDomain());
        assertEquals("two.example", result.getEvents().get(1).getDomain());
        assertEquals(run.getId(), result.getEvents().get(0).getRunId());
        assertEquals("device-1", result.getEvents().get(0).getDeviceId());
        assertTrue(result.getEvents().stream().noneMatch(e -> "unrelated.example".equals(e.getDomain())));

        recorder.onRunFinished(run);
        assertFalse(recorder.isCapturingDevice("device-1"));
        recorder.recordDnsQuery("device-1", "after-finish.example", "A", "test");
        recorder.flush();
        DeviceEventQueryResult afterFinish = recorder.queryEvents(run, 0, null, null, 10);
        assertEquals(2, afterFinish.getEvents().size());
        assertTrue(afterFinish.getEvents().stream().noneMatch(e -> "after-finish.example".equals(e.getDomain())));
    }

    @Test
    void pendingRunWithoutPreparingBufferAndOtherToolsAreIgnored() {
        DiagnosticRun pending = run("run-000000000000000000000004", "device-1", DiagnosticRunState.PENDING, clock.instant());
        assertFalse(recorder.isCapturingDevice("device-1"));
        recorder.recordDnsQuery("device-1", "pending.example", "A", "test");
        assertEquals(0, recorder.queryEvents(pending, 0, null, null, 10).getEvents().size());

        DiagnosticRun doctor = run("run-000000000000000000000005", "device-1", DiagnosticRunState.PENDING, clock.instant());
        doctor.setTool("DOCTOR_DIAGNOSIS");
        recorder.onRunPreparing(doctor);
        assertFalse(recorder.isCapturingDevice("device-1"));
        recorder.recordDnsQuery("device-1", "doctor.example", "A", "test");
        assertEquals(0, recorder.queryEvents(doctor, 0, null, null, 10).getEvents().size());

        DiagnosticRun running = run("run-000000000000000000000099", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunPreparing(running);
        assertFalse(recorder.isCapturingDevice("device-1"));
    }

    @Test
    void preRollCapturesEventsWhilePendingMergesIntoRunAndNotifiesCaptureState() {
        java.util.concurrent.atomic.AtomicInteger notifications = new java.util.concurrent.atomic.AtomicInteger();
        recorder.setCaptureStateListener(notifications::incrementAndGet);
        DiagnosticRun run = run("run-000000000000000000000030", "device-1", DiagnosticRunState.PENDING, clock.instant());
        Instant recordedAt = clock.instant();
        assertFalse(recorder.isCapturingDevice("device-1"));
        recorder.onRunPreparing(run);
        assertEquals(1, notifications.get());
        assertTrue(recorder.isCapturingDevice("device-1"));
        assertFalse(recorder.isCapturingDevice("device-2"));
        assertEquals(Set.of("device-1"), recorder.getActiveDeviceIds());
        assertTrue(recorder.isRunActive(run.getId()));
        assertTrue(recorder.isPreparingRun(run.getId(), "device-1"));
        assertFalse(recorder.isPreparingRun(run.getId(), "device-2"));

        recorder.recordDnsQuery("device-1", "one.example", "A", "test");
        clock.advanceSeconds(2);
        Instant secondAt = clock.instant();
        recorder.recordDnsQuery("device-1", "two.example", "A", "test");
        recorder.recordDnsQuery("device-2", "ignored.example", "A", "test");
        DeviceEventQueryResult preRoll = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(2, preRoll.getEvents().size());
        assertEquals(List.of(1L, 2L), preRoll.getEvents().stream().map(DeviceEvent::getSeq).toList());
        assertEquals(List.of("one.example", "two.example"),
                preRoll.getEvents().stream().map(DeviceEvent::getDomain).toList());
        assertTrue(preRoll.getEvents().stream().allMatch(e -> run.getId().equals(e.getRunId())));
        assertTrue(preRoll.getEvents().stream().allMatch(e -> "device-1".equals(e.getDeviceId())));
        assertEquals(recordedAt, preRoll.getEvents().get(0).getTs());
        assertEquals(secondAt, preRoll.getEvents().get(1).getTs());
        assertEquals(2, recorder.listAllEvents(run).size());
        assertEquals(2, recorder.getProgress(run.getId()).getEvents());
        assertEquals(0, recorder.getProgress(run.getId()).getDropped());
        DeviceEventRecorder.PreRollStats preparingStats = recorder.getPreRollStats(run.getId());
        assertEquals(2, preparingStats.getEvents());
        assertEquals(0, preparingStats.getDropped());

        clock.advanceSeconds(3);
        Instant startedAt = clock.instant();
        run.setStartedAt(startedAt);
        recorder.onRunStarted(run);
        assertEquals(2, notifications.get());
        assertFalse(recorder.isPreparingRun(run.getId(), "device-1"));
        assertTrue(recorder.getActiveDeviceIds().contains("device-1"));
        DeviceEventQueryResult merged = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(2, merged.getEvents().size());
        assertEquals(List.of(1L, 2L), merged.getEvents().stream().map(DeviceEvent::getSeq).toList());
        assertEquals(recordedAt, merged.getEvents().get(0).getTs());
        assertEquals(secondAt, merged.getEvents().get(1).getTs());
        assertTrue(merged.getEvents().stream().allMatch(e -> e.getTs().isBefore(startedAt)));
        assertTrue(merged.getEvents().stream().allMatch(e -> run.getId().equals(e.getRunId())));
        assertEquals(2, recorder.getPreRollStats(run.getId()).getEvents());
        assertEquals(0, recorder.getPreRollStats(run.getId()).getDropped());

        recorder.recordDnsQuery("device-1", "three.example", "A", "test");
        DeviceEventQueryResult active = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(List.of(1L, 2L, 3L), active.getEvents().stream().map(DeviceEvent::getSeq).toList());
        assertTrue(recorder.flush());
        List<String> raw = store.listEventJson(run.getId());
        assertEquals(3, raw.size());
        assertEquals(List.of(1L, 2L, 3L), raw.stream().map(this::seqOf).toList());
    }

    @Test
    void preRollCapsAtFiveHundredEventsEvictsOldestAndCountsDrops() {
        smallRecorder(5000, 2097152L, 500);
        DiagnosticRun run = run("run-000000000000000000000031", "device-1", DiagnosticRunState.PENDING, clock.instant());
        recorder.onRunPreparing(run);
        for (int i = 0; i < 505; i++) {
            recorder.recordDnsQuery("device-1", "ev" + i + ".example", "A", "test");
        }
        assertEquals(500, recorder.getProgress(run.getId()).getEvents());
        assertEquals(5, recorder.getProgress(run.getId()).getDropped());
        assertEquals(500, recorder.getPreRollStats(run.getId()).getEvents());
        assertEquals(5, recorder.getPreRollStats(run.getId()).getDropped());
        DeviceEventQueryResult buffered = recorder.queryEvents(run, 0, null, null, 1000);
        assertEquals(500, buffered.getEvents().size());
        assertEquals(1L, buffered.getEvents().get(0).getSeq());
        assertEquals("ev5.example", buffered.getEvents().get(0).getDomain());
        assertEquals(500L, buffered.getEvents().get(499).getSeq());
        assertEquals("ev504.example", buffered.getEvents().get(499).getDomain());
        assertEquals(5, buffered.getDropped());

        Instant startedAt = clock.instant();
        run.setStartedAt(startedAt);
        recorder.onRunStarted(run);
        DeviceEventQueryResult merged = recorder.queryEvents(run, 0, null, null, 1000);
        assertEquals(500, merged.getEvents().size());
        assertEquals(1L, merged.getEvents().get(0).getSeq());
        assertEquals("ev5.example", merged.getEvents().get(0).getDomain());
        assertEquals(500L, merged.getEvents().get(499).getSeq());
        assertEquals(5, merged.getDropped());
        assertTrue(merged.getEvents().stream().allMatch(e -> run.getId().equals(e.getRunId())));
        assertEquals(500, recorder.getPreRollStats(run.getId()).getEvents());
        assertEquals(5, recorder.getPreRollStats(run.getId()).getDropped());
        assertTrue(recorder.flush());
        assertEquals(500, store.listEventJson(run.getId()).size());
        recorder.onRunFinished(run);
        assertEquals(500, recorder.getProgress(run.getId()).getEvents());
        assertEquals(5, recorder.getProgress(run.getId()).getDropped());
        assertEquals(500, recorder.getPreRollStats(run.getId()).getEvents());
        assertEquals(5, recorder.getPreRollStats(run.getId()).getDropped());
    }

    @Test
    void preRollTwoMinuteWindowPrunesOldEventsAtAppendAndMerge() {
        smallRecorder(5000, 2097152L, 500);
        DiagnosticRun run = run("run-000000000000000000000032", "device-1", DiagnosticRunState.PENDING, clock.instant());
        recorder.onRunPreparing(run);
        recorder.recordDnsQuery("device-1", "old.example", "A", "test");
        clock.advanceSeconds(121);
        Instant appendedAt = clock.instant();
        recorder.recordDnsQuery("device-1", "new.example", "A", "test");
        assertEquals(1, recorder.getProgress(run.getId()).getEvents());
        assertEquals(1, recorder.getProgress(run.getId()).getDropped());
        assertEquals(1, recorder.getPreRollStats(run.getId()).getEvents());
        assertEquals(1, recorder.getPreRollStats(run.getId()).getDropped());
        DeviceEventQueryResult pruned = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(List.of("new.example"),
                pruned.getEvents().stream().map(DeviceEvent::getDomain).toList());
        assertEquals(1L, pruned.getEvents().get(0).getSeq());
        assertEquals(1, pruned.getDropped());

        clock.advanceSeconds(10);
        run.setStartedAt(clock.instant());
        recorder.onRunStarted(run);
        DeviceEventQueryResult merged = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(1, merged.getEvents().size());
        assertEquals("new.example", merged.getEvents().get(0).getDomain());
        assertEquals(appendedAt, merged.getEvents().get(0).getTs());
        assertEquals(1, merged.getDropped());
        assertEquals(1, recorder.getPreRollStats(run.getId()).getEvents());
        assertEquals(1, recorder.getPreRollStats(run.getId()).getDropped());
        recorder.onRunFinished(run);
        assertTrue(recorder.flush());

        DiagnosticRun staleMerge = run("run-000000000000000000000033", "device-1", DiagnosticRunState.PENDING,
                clock.instant());
        recorder.onRunPreparing(staleMerge);
        recorder.recordDnsQuery("device-1", "stale.example", "A", "test");
        clock.advanceSeconds(121);
        staleMerge.setStartedAt(clock.instant());
        recorder.onRunStarted(staleMerge);
        DeviceEventQueryResult afterCutoff = recorder.queryEvents(staleMerge, 0, null, null, 100);
        assertEquals(0, afterCutoff.getEvents().size());
        assertEquals(1, afterCutoff.getDropped());
        assertEquals(0, recorder.getPreRollStats(staleMerge.getId()).getEvents());
        assertEquals(1, recorder.getPreRollStats(staleMerge.getId()).getDropped());
        assertEquals(0, recorder.getProgress(staleMerge.getId()).getEvents());
        assertEquals(1, recorder.getProgress(staleMerge.getId()).getDropped());
    }

    @Test
    void preRollIsPerDeviceIsolatedReleasedOnFinishRemoveClearAndNotPersistedBeforeMerge() {
        java.util.concurrent.atomic.AtomicInteger notifications = new java.util.concurrent.atomic.AtomicInteger();
        recorder.setCaptureStateListener(notifications::incrementAndGet);
        DiagnosticRun first = run("run-000000000000000000000034", "device-1", DiagnosticRunState.PENDING, clock.instant());
        DiagnosticRun second = run("run-000000000000000000000035", "device-2", DiagnosticRunState.PENDING, clock.instant());
        recorder.onRunPreparing(first);
        recorder.onRunPreparing(second);
        assertEquals(2, notifications.get());
        assertEquals(Set.of("device-1", "device-2"), recorder.getActiveDeviceIds());
        recorder.recordDnsQuery("device-1", "one.example", "A", "test");
        recorder.recordDnsQuery("device-2", "two.example", "A", "test");
        DeviceEventQueryResult firstEvents = recorder.queryEvents(first, 0, null, null, 100);
        DeviceEventQueryResult secondEvents = recorder.queryEvents(second, 0, null, null, 100);
        assertEquals(List.of("one.example"),
                firstEvents.getEvents().stream().map(DeviceEvent::getDomain).toList());
        assertEquals(List.of("two.example"),
                secondEvents.getEvents().stream().map(DeviceEvent::getDomain).toList());
        assertEquals(first.getId(), firstEvents.getEvents().get(0).getRunId());
        assertEquals(second.getId(), secondEvents.getEvents().get(0).getRunId());

        recorder.onRunFinished(first);
        assertEquals(3, notifications.get());
        assertFalse(recorder.isCapturingDevice("device-1"));
        assertTrue(recorder.isCapturingDevice("device-2"));
        assertEquals(0, recorder.getProgress(first.getId()).getEvents());
        assertTrue(recorder.flush());
        assertTrue(store.listEventJson(first.getId()).isEmpty());
        assertEquals(1, recorder.queryEvents(second, 0, null, null, 100).getEvents().size());

        recorder.onRunRemoved(second.getId());
        assertEquals(4, notifications.get());
        assertFalse(recorder.isCapturingDevice("device-2"));
        assertNull(recorder.getProgress(second.getId()));
        assertTrue(recorder.getActiveDeviceIds().isEmpty());

        DiagnosticRun third = run("run-000000000000000000000036", "device-1", DiagnosticRunState.PENDING, clock.instant());
        recorder.onRunPreparing(third);
        assertTrue(recorder.isCapturingDevice("device-1"));
        recorder.clearAll();
        assertFalse(recorder.isCapturingDevice("device-1"));
        assertNull(recorder.getProgress(third.getId()));
        assertTrue(recorder.getActiveDeviceIds().isEmpty());
    }

    @Test
    void oversizedEventIsDroppedFromRingAndNotPersisted() throws Exception {
        smallRecorder(100, 500L, 50);
        DiagnosticRun run = run("run-000000000000000000000006", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        recorder.recordDnsQuery("device-1", "small.example", "A", "test");
        recorder.recordFilterDecision("device-1", "tracker.example", "blocked", "pattern",
                "x".repeat(500), 7, "list", 3, null, "test");
        DeviceEventQueryResult active = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(1, active.getEvents().size());
        assertEquals(1L, active.getEvents().get(0).getSeq());
        assertEquals(1, active.getDropped());
        assertEquals(1, recorder.getProgress(run.getId()).getEvents());
        assertEquals(1, recorder.getProgress(run.getId()).getDropped());

        recorder.onRunFinished(run);
        assertTrue(recorder.flush());
        List<String> raw = store.listEventJson(run.getId());
        assertEquals(1, raw.size());
        assertEquals(1L, seqOf(raw.get(0)));
        DeviceEventQueryResult finished = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(1, finished.getEvents().size());
        assertEquals(1L, finished.getEvents().get(0).getSeq());
        assertEquals(1, finished.getDropped());
    }

    @Test
    void configValuesAndQueueCapacityAreClamped() {
        DeviceEventRecorder clamped = new DeviceEventRecorder(store, mapper, clock, executor,
                Integer.MAX_VALUE, Long.MAX_VALUE, 500, 120L, Integer.MAX_VALUE);
        try {
            assertEquals(DeviceEventRecorder.MAX_EVENTS_LIMIT, clamped.getMaxEvents());
            assertEquals(DeviceEventRecorder.MAX_EVENT_BYTES_LIMIT, clamped.getMaxEventBytes());
            assertEquals(DeviceEventRecorder.MAX_PERSISTENCE_QUEUE_CAPACITY, clamped.getPersistenceQueueCapacity());
        } finally {
            clamped.shutdown();
        }
        DeviceEventRecorder defaults = new DeviceEventRecorder(store, mapper, clock, executor,
                -1, -1L, 500, 120L, -1);
        try {
            assertEquals(DeviceEventRecorder.DEFAULT_MAX_EVENTS, defaults.getMaxEvents());
            assertEquals(DeviceEventRecorder.DEFAULT_MAX_EVENT_BYTES, defaults.getMaxEventBytes());
            assertEquals(DeviceEventRecorder.DEFAULT_PERSISTENCE_QUEUE_CAPACITY,
                    defaults.getPersistenceQueueCapacity());
        } finally {
            defaults.shutdown();
        }
        DeviceEventRecorder zeroPreRoll = new DeviceEventRecorder(store, mapper, clock, executor,
                100, 2097152L, 0, 0L);
        try {
            assertEquals(DeviceEventRecorder.DEFAULT_PRE_ROLL_MAX_EVENTS, zeroPreRoll.getPreRollMaxEvents());
            assertEquals(DeviceEventRecorder.DEFAULT_PRE_ROLL_SECONDS, zeroPreRoll.getPreRollSeconds());
        } finally {
            zeroPreRoll.shutdown();
        }
    }

    @Test
    void boundedQueueCoalescesPersistenceAndCountsDroppedRequests() throws Exception {
        DiagnosticRunStore blockingStore = mock(DiagnosticRunStore.class);
        CountDownLatch appendEntered = new CountDownLatch(1);
        CountDownLatch releaseAppend = new CountDownLatch(1);
        doAnswer(inv -> {
            appendEntered.countDown();
            assertTrue(releaseAppend.await(5, TimeUnit.SECONDS));
            return null;
        }).when(blockingStore).appendEvents(anyString(), any(), anyInt(), any());
        List<List<String>> replaced = new java.util.concurrent.CopyOnWriteArrayList<>();
        doAnswer(inv -> {
            replaced.add(new ArrayList<>(inv.getArgument(1)));
            return null;
        }).when(blockingStore).replaceEvents(anyString(), any(), any());

        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-queue-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(blockingStore, mapper, clock, executor,
                100, 2097152L, 500, 120L, 1);
        DiagnosticRun run = run("run-000000000000000000000014", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        recorder.recordDnsQuery("device-1", "one.example", "A", "test");
        assertTrue(appendEntered.await(5, TimeUnit.SECONDS));
        recorder.recordDnsQuery("device-1", "two.example", "A", "test");
        assertTrue(recorder.getPendingPersistenceCount() <= recorder.getPersistenceQueueCapacity() + 1);
        assertEquals(2, recorder.getPendingPersistenceCount());
        recorder.onRunFinished(run);
        assertTrue(recorder.getPersistenceQueueDroppedCount() >= 1);
        assertTrue(recorder.getPendingPersistenceCount() <= recorder.getPersistenceQueueCapacity() + 1);
        releaseAppend.countDown();
        assertTrue(recorder.flush());
        assertEquals(1, replaced.size());
        assertEquals(2, replaced.get(0).size());
    }

    @Test
    void finishedEventsPersistInRedisSurviveRemovalOnlyUntilRunRemovedAndNoUnrelatedKeysTouched() {
        smallRecorder(20, 2097152L, 500);
        DiagnosticRun run = run("run-000000000000000000000007", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        for (int i = 0; i < 10; i++) {
            recorder.recordDnsQuery("device-1", "e" + i + ".example", "A", "test");
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.set("unrelated:key", "keep");
            jedis.set("recording:analysis:key", "keep");
        }
        recorder.onRunFinished(run);
        assertTrue(recorder.flush());
        assertEquals(10, store.eventCount(run.getId()));
        List<String> raw = store.listEventJson(run.getId());
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L),
                raw.stream().map(this::seqOf).collect(Collectors.toList()));
        DeviceEventQueryResult finished = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(10, finished.getEvents().size());
        assertEquals(0, finished.getDropped());
        assertEquals(10, recorder.getProgress(run.getId()).getEvents());

        DiagnosticRunMarker marker = new DiagnosticRunMarker("marker-1", clock.instant(), null, clock.instant());
        recorder.recordPlaybackMarker(run, marker);
        assertTrue(recorder.flush());
        List<String> withMarker = store.listEventJson(run.getId());
        assertEquals(11, withMarker.size());
        assertEquals(11L, seqOf(withMarker.get(10)));
        DeviceEvent markerEvent = recorder.queryEvents(run, 0, null, null, 100).getEvents().get(10);
        assertEquals(DeviceEventStage.PLAYBACK_MARKER, markerEvent.getStage());
        assertEquals("run-api", markerEvent.getSource());

        store.remove(run.getId());
        recorder.onRunRemoved(run.getId());
        assertNull(recorder.getProgress(run.getId()));
        assertTrue(store.listEventJson(run.getId()).isEmpty());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get(DiagnosticRunStore.eventsKey(run.getId())));
            assertEquals("keep", jedis.get("unrelated:key"));
            assertEquals("keep", jedis.get("recording:analysis:key"));
        }
    }

    @Test
    void torSummaryEventIsMeasuredAllowlistedAndNotInstrumentedListUpdated() {
        DiagnosticRun run = run("run-000000000000000000000007", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        DeviceEventQueryResult empty = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(empty, DeviceEventStage.TOR));
        assertFalse(DeviceEventRecorder.NOT_INSTRUMENTED_STAGES.contains(DeviceEventStage.TOR));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(empty, DeviceEventStage.QUIC));

        recorder.recordTorSummary("device-1", "probe_ipv4_over_tor_ipv6_failed", 42L, "tor-probe");
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(1, result.getEvents().size());
        DeviceEvent event = result.getEvents().get(0);
        assertEquals(DeviceEventStage.TOR, event.getStage());
        assertEquals("probe_ipv4_over_tor_ipv6_failed", event.getDecision());
        assertEquals(42L, event.getLatencyMs());
        assertEquals("tor-probe", event.getSource());
        assertNull(event.getDomain());
        assertEquals(DeviceEventAvailability.MEASURED, availabilityOf(result, DeviceEventStage.TOR));
    }

    @Test
    void availabilityMarksNotInstrumentedStagesAndMeasuredStages() {
        DiagnosticRun run = run("run-000000000000000000000008", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        DeviceEventQueryResult empty = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(empty, DeviceEventStage.QUIC));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(empty, DeviceEventStage.DNS_CNAME));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(empty, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(empty, DeviceEventStage.DNS_QUERY));
        assertTrue(empty.getEvents().isEmpty());
        assertNull(empty.getNextAfterSeq());
        assertFalse(empty.isHasMore());

        recorder.recordDnsQuery("device-1", "example.com", "A", "test");
        DeviceEventQueryResult measured = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.MEASURED, availabilityOf(measured, DeviceEventStage.DNS_QUERY));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(measured, DeviceEventStage.QUIC));
    }

    @Test
    void queryFiltersAfterSeqStageDomainAndPagesInOrder() {
        DiagnosticRun run = run("run-000000000000000000000009", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        recorder.recordDnsQuery("device-1", "A.example", "A", "test");
        recorder.recordFilterDecision("device-1", "b.example", "blocked", "pattern", "rule", 1, "list", 2,
                null, "test");
        recorder.recordDnsQuery("device-1", "b.example", "AAAA", "test");
        recorder.recordAbort("device-1", "c.example", "timeout", "test");
        recorder.recordDnsQuery("device-1", "c.example", "A", "test");
        recorder.recordDnsQuery("device-1", "c.example", "A", "test");
        recorder.recordDnsQuery("device-1", "c.example", "A", "test");

        DeviceEventQueryResult page1 = recorder.queryEvents(run, 0, null, null, 3);
        assertEquals(3, page1.getEvents().size());
        assertTrue(page1.isHasMore());
        assertEquals(3L, page1.getNextAfterSeq());
        DeviceEventQueryResult page2 = recorder.queryEvents(run, page1.getNextAfterSeq(), null, null, 3);
        assertEquals(List.of(4L, 5L, 6L),
                page2.getEvents().stream().map(DeviceEvent::getSeq).collect(Collectors.toList()));
        assertTrue(page2.isHasMore());
        DeviceEventQueryResult page3 = recorder.queryEvents(run, page2.getNextAfterSeq(), null, null, 3);
        assertEquals(List.of(7L), page3.getEvents().stream().map(DeviceEvent::getSeq).collect(Collectors.toList()));
        assertFalse(page3.isHasMore());
        assertNull(page3.getNextAfterSeq());

        DeviceEventQueryResult decisions = recorder.queryEvents(run, 0, DeviceEventStage.FILTER_DECISION, null, 100);
        assertEquals(1, decisions.getEvents().size());
        assertEquals(2L, decisions.getEvents().get(0).getSeq());
        DeviceEventQueryResult domain = recorder.queryEvents(run, 0, null, "C.EXAMPLE", 100);
        assertEquals(4, domain.getEvents().size());
        assertTrue(domain.getEvents().stream().allMatch(e -> "c.example".equals(e.getDomain())));
    }

    @Test
    void clearAllDropsQueuedPersistenceAndNeverRecreatesKeysAfterDeleteAll() throws Exception {
        smallRecorder(10, 2097152L, 500);
        DiagnosticRun run = run("run-000000000000000000000010", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        for (int i = 0; i < 10; i++) {
            recorder.recordDnsQuery("device-1", "e" + i + ".example", "A", "test");
        }
        recorder.clearAll();
        store.deleteAll();
        recorder.flush();
        Thread.sleep(100);
        try (Jedis jedis = pool.getResource()) {
            Set<String> keys = jedis.keys("analysis:*");
            assertTrue(keys.isEmpty(), "analysis keys recreated: " + keys);
        }
        assertFalse(recorder.isCapturingDevice("device-1"));
        assertNull(recorder.getProgress(run.getId()));
    }

    @Test
    void failOpenWhenRedisStoreThrows() {
        DiagnosticRunStore failingStore = mock(DiagnosticRunStore.class);
        doThrow(new RuntimeException("SECRET_REDIS_FAILURE")).when(failingStore)
                .appendEvents(anyString(), any(), anyInt(), any());
        doThrow(new RuntimeException("SECRET_REDIS_FAILURE")).when(failingStore)
                .replaceEvents(anyString(), any(), any());
        doThrow(new RuntimeException("SECRET_REDIS_FAILURE")).when(failingStore).listEventJson(anyString());
        DiagnosticRun run = run("run-000000000000000000000011", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-failopen-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(failingStore, mapper, clock, executor, 100, 2097152L, 50, 120L);
        recorder.onRunStarted(run);
        recorder.recordDnsQuery("device-1", "example.com", "A", "test");
        recorder.recordFilterDecision("device-1", "example.com", "blocked", "pattern", "rule", 1, "list", 2,
                null, "test");
        assertTrue(recorder.flush());
        DeviceEventQueryResult active = recorder.queryEvents(run, 0, null, null, 10);
        assertEquals(2, active.getEvents().size());
        recorder.onRunFinished(run);
        DeviceEventQueryResult finished = recorder.queryEvents(run, 0, null, null, 10);
        assertEquals(0, finished.getEvents().size());
        assertNotNull(recorder.getProgress(run.getId()));
    }

    @Test
    void concurrentRecordingAllocatesUniqueOrderedSequences() throws Exception {
        smallRecorder(5000, 2097152L, 500);
        DiagnosticRun run = run("run-000000000000000000000012", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        int threads = 8;
        int perThread = 100;
        ExecutorService workers = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            workers.execute(() -> {
                try {
                    start.await(5, TimeUnit.SECONDS);
                    for (int i = 0; i < perThread; i++) {
                        recorder.recordDnsQuery("device-1", "example.com", "A", "test");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(20, TimeUnit.SECONDS));
        workers.shutdownNow();
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 2000);
        assertEquals(threads * perThread, result.getEvents().size());
        List<Long> seqs = result.getEvents().stream().map(DeviceEvent::getSeq).collect(Collectors.toList());
        for (int i = 0; i < seqs.size(); i++) {
            assertEquals(i + 1L, seqs.get(i));
        }
        recorder.flush();
        List<String> raw = store.listEventJson(run.getId());
        assertEquals(threads * perThread, raw.size());
        List<Long> persistedSeq = raw.stream().map(this::seqOf).collect(Collectors.toList());
        assertEquals(seqs, persistedSeq);
    }

    @Test
    void activePersistenceDrainsBurstInBoundedOrderedBatches() throws Exception {
        DiagnosticRunStore spyStore = org.mockito.Mockito.spy(store);
        List<List<String>> appendedBatches = new java.util.concurrent.CopyOnWriteArrayList<>();
        CountDownLatch firstAppendEntered = new CountDownLatch(1);
        CountDownLatch releaseFirstAppend = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean firstAppend = new java.util.concurrent.atomic.AtomicBoolean(true);
        doAnswer(inv -> {
            List<String> jsons = new ArrayList<>(inv.getArgument(1));
            appendedBatches.add(jsons);
            if (firstAppend.compareAndSet(true, false)) {
                firstAppendEntered.countDown();
                if (!releaseFirstAppend.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("append not released");
                }
            }
            return inv.callRealMethod();
        }).when(spyStore).appendEvents(anyString(), any(), anyInt(), any());

        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-batch-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(spyStore, mapper, clock, executor, 5000, 2097152L, 500, 120L);
        DiagnosticRun run = run("run-000000000000000000000037", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        recorder.recordDnsQuery("device-1", "bootstrap.example", "A", "test");
        assertTrue(firstAppendEntered.await(5, TimeUnit.SECONDS));
        int burst = DeviceEventRecorder.MAX_PERSIST_BATCH_EVENTS * 3 + 17;
        for (int i = 0; i < burst; i++) {
            recorder.recordDnsQuery("device-1", "burst-" + i + ".example", "A", "test");
        }
        releaseFirstAppend.countDown();
        assertTrue(recorder.flush());

        int total = burst + 1;
        List<String> raw = spyStore.listEventJson(run.getId());
        assertEquals(total, raw.size());
        List<Long> seqs = raw.stream().map(this::seqOf).collect(Collectors.toList());
        for (int i = 0; i < seqs.size(); i++) {
            assertEquals(i + 1L, seqs.get(i));
        }
        int expectedMinBatches = (total + DeviceEventRecorder.MAX_PERSIST_BATCH_EVENTS - 1)
                / DeviceEventRecorder.MAX_PERSIST_BATCH_EVENTS;
        assertTrue(appendedBatches.size() >= expectedMinBatches,
                "batches=" + appendedBatches.size());
        int appendedEvents = 0;
        for (List<String> batch : appendedBatches) {
            assertFalse(batch.isEmpty());
            assertTrue(batch.size() <= DeviceEventRecorder.MAX_PERSIST_BATCH_EVENTS,
                    "batch size " + batch.size());
            long bytes = 0;
            for (String json : batch) {
                bytes += json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            }
            assertTrue(batch.size() == 1 || bytes <= DeviceEventRecorder.MAX_PERSIST_BATCH_BYTES,
                    "batch bytes " + bytes);
            appendedEvents += batch.size();
        }
        assertEquals(total, appendedEvents);
    }

    @Test
    void activePersistenceBoundsBatchesByUtf8BytesWithMultiByteEvents() throws Exception {
        DiagnosticRunStore spyStore = org.mockito.Mockito.spy(store);
        List<List<String>> appendedBatches = new CopyOnWriteArrayList<>();
        doAnswer(inv -> {
            appendedBatches.add(new ArrayList<>(inv.getArgument(1)));
            return inv.callRealMethod();
        }).when(spyStore).appendEvents(anyString(), any(), anyInt(), any());
        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-utf8-batch-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(spyStore, mapper, clock, executor, 5000, 2097152L, 500, 120L);
        String multiByteDevice = "d" + "测".repeat(25000);
        DiagnosticRun run = run("run-00000000000000000000000040", multiByteDevice,
                DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        for (int i = 0; i < 3; i++) {
            recorder.recordDnsQuery(multiByteDevice, "utf8-" + i + ".example", "A", "test");
        }
        assertTrue(recorder.flush());

        List<String> raw = spyStore.listEventJson(run.getId());
        assertEquals(3, raw.size());
        for (int i = 0; i < raw.size(); i++) {
            assertEquals(i + 1L, seqOf(raw.get(i)));
            String json = raw.get(i);
            int utf8Bytes = json.getBytes(StandardCharsets.UTF_8).length;
            assertTrue(utf8Bytes > json.length(), "event JSON should contain multi-byte UTF-8");
            assertTrue(utf8Bytes > DeviceEventRecorder.MAX_PERSIST_BATCH_BYTES / 2,
                    "each event should exceed half the byte cap: " + utf8Bytes);
            assertTrue((long) utf8Bytes * 2 > DeviceEventRecorder.MAX_PERSIST_BATCH_BYTES,
                    "two events should exceed the byte cap: " + utf8Bytes);
        }
        assertEquals(3, appendedBatches.size(),
                "each ~75 KiB UTF-8 event must be persisted in its own byte-capped batch");
        for (List<String> batch : appendedBatches) {
            assertEquals(1, batch.size());
            long bytes = batch.get(0).getBytes(StandardCharsets.UTF_8).length;
            assertTrue(bytes <= DeviceEventRecorder.MAX_PERSIST_BATCH_BYTES,
                    "batch bytes " + bytes);
        }
    }

    @Test
    void activePersistencePersistsSingleOversizedEventAloneAndContinues() throws Exception {
        DiagnosticRunStore spyStore = org.mockito.Mockito.spy(store);
        List<List<String>> appendedBatches = new CopyOnWriteArrayList<>();
        doAnswer(inv -> {
            appendedBatches.add(new ArrayList<>(inv.getArgument(1)));
            return inv.callRealMethod();
        }).when(spyStore).appendEvents(anyString(), any(), anyInt(), any());
        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-oversized-batch-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(spyStore, mapper, clock, executor, 5000, 2097152L, 500, 120L);
        String hugeDevice = "x".repeat(140 * 1024);
        DiagnosticRun run = run("run-00000000000000000000000041", hugeDevice,
                DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        recorder.recordDnsQuery(hugeDevice, "oversized-1.example", "A", "test");
        assertTrue(recorder.flush());
        recorder.recordDnsQuery(hugeDevice, "oversized-2.example", "A", "test");
        assertTrue(recorder.flush());

        List<String> raw = spyStore.listEventJson(run.getId());
        assertEquals(2, raw.size());
        assertEquals(1L, seqOf(raw.get(0)));
        assertEquals(2L, seqOf(raw.get(1)));
        assertEquals(2, appendedBatches.size());
        for (List<String> batch : appendedBatches) {
            assertEquals(1, batch.size(), "an event above the byte cap must be appended alone");
            long bytes = batch.get(0).getBytes(StandardCharsets.UTF_8).length;
            assertTrue(bytes > DeviceEventRecorder.MAX_PERSIST_BATCH_BYTES,
                    "oversized event should exceed the byte cap: " + bytes);
        }
    }

    @Test
    void activePersistenceRetriesAfterMidDrainAppendFailureInOrder() throws Exception {
        DiagnosticRunStore spyStore = org.mockito.Mockito.spy(store);
        List<List<String>> appendAttempts = new CopyOnWriteArrayList<>();
        AtomicInteger appendCalls = new AtomicInteger();
        CountDownLatch firstAppendEntered = new CountDownLatch(1);
        CountDownLatch releaseFirstAppend = new CountDownLatch(1);
        doAnswer(inv -> {
            int call = appendCalls.incrementAndGet();
            appendAttempts.add(new ArrayList<>(inv.getArgument(1)));
            if (call == 1) {
                firstAppendEntered.countDown();
                if (!releaseFirstAppend.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("first append not released");
                }
            } else if (call == 2) {
                throw new RuntimeException("mid-drain append failure");
            }
            return inv.callRealMethod();
        }).when(spyStore).appendEvents(anyString(), any(), anyInt(), any());
        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-retry-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(spyStore, mapper, clock, executor, 5000, 2097152L, 500, 120L);
        DiagnosticRun run = run("run-00000000000000000000000042", "device-1",
                DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        recorder.recordDnsQuery("device-1", "bootstrap-retry.example", "A", "test");
        assertTrue(firstAppendEntered.await(5, TimeUnit.SECONDS));
        int burst = DeviceEventRecorder.MAX_PERSIST_BATCH_EVENTS + 50;
        for (int i = 0; i < burst; i++) {
            recorder.recordDnsQuery("device-1", "retry-" + i + ".example", "A", "test");
        }
        releaseFirstAppend.countDown();
        assertTrue(recorder.flush());

        int total = burst + 1;
        List<String> raw = spyStore.listEventJson(run.getId());
        assertEquals(total, raw.size());
        List<Long> seqs = raw.stream().map(this::seqOf).collect(Collectors.toList());
        for (int i = 0; i < seqs.size(); i++) {
            assertEquals(i + 1L, seqs.get(i));
        }
        assertTrue(appendAttempts.size() >= 4, "attempts=" + appendAttempts.size());
        assertEquals(1, appendAttempts.get(0).size());
        assertEquals(1L, seqOf(appendAttempts.get(0).get(0)));
        assertEquals(seqOf(appendAttempts.get(1).get(0)), 2L);
        assertEquals(seqOf(appendAttempts.get(2).get(0)), 2L,
                "the failed batch must be retried from the last persisted seq");
    }

    @Test
    void sustainedArrivalStreamDoesNotStarveFinalSnapshotOrExceedBatchCap() throws Exception {
        DiagnosticRunStore mockStore = mock(DiagnosticRunStore.class);
        String runAId = "run-00000000000000000000000043";
        String runBId = "run-00000000000000000000000044";
        String deviceA = "device-a";
        AtomicInteger aAppends = new AtomicInteger();
        AtomicInteger bSnapshotAtAppendCount = new AtomicInteger(-1);
        List<String> appendedA = new CopyOnWriteArrayList<>();
        List<String> persistedB = new CopyOnWriteArrayList<>();
        CountDownLatch firstAppendEntered = new CountDownLatch(1);
        CountDownLatch releaseFirstAppend = new CountDownLatch(1);
        AtomicBoolean firstAppend = new AtomicBoolean(true);
        int injectCalls = 10;
        doAnswer(inv -> {
            String runId = inv.getArgument(0);
            if (!runAId.equals(runId)) {
                return null;
            }
            appendedA.addAll(new ArrayList<>(inv.getArgument(1)));
            int call = aAppends.incrementAndGet();
            if (firstAppend.compareAndSet(true, false)) {
                firstAppendEntered.countDown();
                if (!releaseFirstAppend.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("first append not released");
                }
            }
            if (call <= injectCalls) {
                for (int i = 0; i < DeviceEventRecorder.MAX_PERSIST_BATCH_EVENTS; i++) {
                    recorder.recordDnsQuery(deviceA, "sustain-" + call + "-" + i + ".example", "A", "test");
                }
            }
            return null;
        }).when(mockStore).appendEvents(anyString(), any(), anyInt(), any());
        doAnswer(inv -> {
            if (runBId.equals(inv.getArgument(0))) {
                persistedB.clear();
                persistedB.addAll(new ArrayList<>(inv.getArgument(1)));
                bSnapshotAtAppendCount.set(aAppends.get());
            }
            return null;
        }).when(mockStore).replaceEvents(anyString(), any(), any());
        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-fairness-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(mockStore, mapper, clock, executor, 5000, 2097152L, 500, 120L);
        DiagnosticRun runA = run(runAId, deviceA, DiagnosticRunState.RUNNING, clock.instant());
        DiagnosticRun runB = run(runBId, "device-b", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(runA);
        recorder.recordDnsQuery(deviceA, "bootstrap-fairness.example", "A", "test");
        assertTrue(firstAppendEntered.await(5, TimeUnit.SECONDS));
        int initialBacklog = 650;
        for (int i = 0; i < initialBacklog; i++) {
            recorder.recordDnsQuery(deviceA, "backlog-" + i + ".example", "A", "test");
        }
        recorder.onRunStarted(runB);
        recorder.recordDnsQuery("device-b", "b1.example", "A", "test");
        recorder.recordDnsQuery("device-b", "b2.example", "A", "test");
        recorder.onRunFinished(runB);
        releaseFirstAppend.countDown();
        assertTrue(recorder.flush(20_000L));

        assertTrue(bSnapshotAtAppendCount.get() >= 0, "run B final snapshot did not run");
        assertTrue(bSnapshotAtAppendCount.get() <= 2 * DeviceEventRecorder.MAX_PERSIST_BATCHES_PER_REQUEST,
                "sustained arrivals starved the queued final snapshot: appendCount="
                        + bSnapshotAtAppendCount.get());
        int expectedA = 1 + initialBacklog + injectCalls * DeviceEventRecorder.MAX_PERSIST_BATCH_EVENTS;
        assertEquals(expectedA, appendedA.size());
        List<Long> seqsA = appendedA.stream().map(this::seqOf).collect(Collectors.toList());
        for (int i = 0; i < seqsA.size(); i++) {
            assertEquals(i + 1L, seqsA.get(i));
        }
        assertEquals(2, persistedB.size());
        assertEquals(1L, seqOf(persistedB.get(0)));
        assertEquals(2L, seqOf(persistedB.get(1)));
    }

    @Test
    void nonDeviceAnalysisRunHasEmptyAvailabilityAndIgnoresMarkers() {
        DiagnosticRun run = run("run-000000000000000000000013", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        run.setTool("DOCTOR_DIAGNOSIS");
        recorder.onRunStarted(run);
        recorder.recordDnsQuery("device-1", "ignored.example", "A", "test");
        DiagnosticRunMarker marker = new DiagnosticRunMarker("marker-1", clock.instant(), null, clock.instant());
        recorder.recordPlaybackMarker(run, marker);
        assertTrue(recorder.flush());
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 10);
        assertTrue(result.getAvailability().isEmpty());
        assertTrue(result.getEvents().isEmpty());
        assertEquals(0, result.getDropped());
        assertNull(recorder.getProgress(run.getId()));
        assertTrue(store.listEventJson(run.getId()).isEmpty());
    }

    @Test
    void availabilityDistinguishesMeasuredNoDataAndNotInstrumentedForConditionalStages() {
        Set<DeviceEventStage> present = java.util.EnumSet.of(DeviceEventStage.TLS_HANDSHAKE);
        List<DeviceEventStageAvailability> withEvent = DeviceEventRecorder.availabilityFor(0, present);
        assertEquals(DeviceEventAvailability.MEASURED, availabilityOfList(withEvent, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOfList(withEvent, DeviceEventStage.QUIC));

        Set<DeviceEventStage> instrumented = java.util.EnumSet.of(
                DeviceEventStage.TLS_HANDSHAKE, DeviceEventStage.QUIC, DeviceEventStage.DNS_CNAME);
        List<DeviceEventStageAvailability> registered = DeviceEventRecorder.availabilityFor(0,
                java.util.Collections.emptySet(), instrumented);
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOfList(registered, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOfList(registered, DeviceEventStage.QUIC));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED,
                availabilityOfList(registered, DeviceEventStage.DNS_CNAME));
        assertTrue(DeviceEventRecorder.NOT_INSTRUMENTED_STAGES.contains(DeviceEventStage.DNS_CNAME));
        assertFalse(DeviceEventRecorder.NOT_INSTRUMENTED_STAGES.contains(DeviceEventStage.TLS_HANDSHAKE));
        assertFalse(DeviceEventRecorder.NOT_INSTRUMENTED_STAGES.contains(DeviceEventStage.QUIC));
    }

    @Test
    void externalSinkEventsRequireSinkRegistrationForNoDataAndAllowlistedMetadataOnly() {
        DeviceEventInstrumentationRegistry registry = new DeviceEventInstrumentationRegistry(clock);
        recorder.setInstrumentationRegistry(registry);
        DiagnosticRun run = run("run-000000000000000000000021", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);

        DeviceEventQueryResult unregistered = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED,
                availabilityOf(unregistered, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED,
                availabilityOf(unregistered, DeviceEventStage.QUIC));

        registry.recordHeartbeat(DeviceEventInstrumentationRegistry.SOURCE_TLS_FORWARDER, clock.millis());
        DeviceEventQueryResult tlsOnly = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(tlsOnly, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(tlsOnly, DeviceEventStage.QUIC));

        registry.recordHeartbeat(DeviceEventInstrumentationRegistry.SOURCE_QUIC_PROXY, clock.millis());
        DeviceEventQueryResult bothRegistered = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(bothRegistered, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(bothRegistered, DeviceEventStage.QUIC));

        Instant ts = clock.instant();
        recorder.recordExternalEvent("device-1", DeviceEventStage.TLS_HANDSHAKE, "music.example", 443, "tcp",
                41L, "ok", "tls-forwarder", ts);
        recorder.recordExternalEvent("device-1", DeviceEventStage.QUIC, "video.example", 443, "quic",
                null, "allowed", "quic-proxy", ts);
        // Rejected: non-allowlisted decision, wrong stage, inactive device and content-like domain gets sanitized.
        recorder.recordExternalEvent("device-1", DeviceEventStage.TLS_HANDSHAKE, "x.example", 443, "tcp",
                10L, "allowed", "tls-forwarder", ts);
        recorder.recordExternalEvent("device-1", DeviceEventStage.DNS_QUERY, "x.example", null, null,
                null, "ok", "tls-forwarder", ts);
        recorder.recordExternalEvent("device-2", DeviceEventStage.QUIC, "x.example", 443, "quic",
                null, "allowed", "quic-proxy", ts);
        recorder.recordExternalEvent("device-1", DeviceEventStage.TLS_HANDSHAKE,
                "https://secret.example/path?token=SECRET", 443, "tcp", 5L, "timeout", "tls-forwarder", ts);

        List<DeviceEvent> events = recorder.listAllEvents(run);
        assertEquals(3, events.size());
        DeviceEvent tls = events.get(0);
        assertEquals(DeviceEventStage.TLS_HANDSHAKE, tls.getStage());
        assertEquals("music.example", tls.getDomain());
        assertEquals("tls-forwarder", tls.getSource());
        assertEquals("ok", tls.getDecision());
        assertEquals(41L, tls.getLatencyMs());
        assertEquals(ts, tls.getTs());
        DeviceEvent quic = events.get(1);
        assertEquals(DeviceEventStage.QUIC, quic.getStage());
        assertEquals("allowed", quic.getDecision());
        DeviceEvent timeout = events.get(2);
        assertEquals("timeout", timeout.getDecision());
        assertEquals("secret.example", timeout.getDomain());
        assertFalse(events.stream().anyMatch(e -> "x.example".equals(e.getDomain())));
        assertTrue(events.stream().noneMatch(e -> e.getDomain() != null && e.getDomain().contains("SECRET")));

        DeviceEventQueryResult measured = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.MEASURED, availabilityOf(measured, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.MEASURED, availabilityOf(measured, DeviceEventStage.QUIC));

        clock.advanceSeconds(11);
        DeviceEventQueryResult stale = recorder.queryEvents(run, 0, null, null, 100);
        // present events remain measured; instrumented-but-absent stage drops back to not_instrumented
        assertEquals(DeviceEventAvailability.MEASURED, availabilityOf(stale, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.MEASURED, availabilityOf(stale, DeviceEventStage.QUIC));
        DiagnosticRun emptyRun = run("run-000000000000000000000022", "device-2", DiagnosticRunState.RUNNING,
                clock.instant());
        recorder.onRunStarted(emptyRun);
        DeviceEventQueryResult staleEmpty = recorder.queryEvents(emptyRun, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED,
                availabilityOf(staleEmpty, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(staleEmpty, DeviceEventStage.QUIC));
    }

    @Test
    void quicProxyHeartbeatAloneMarksOnlyQuicInstrumentedNotTlsHandshake() {
        DeviceEventInstrumentationRegistry registry = new DeviceEventInstrumentationRegistry(clock);
        recorder.setInstrumentationRegistry(registry);
        DiagnosticRun run = run("run-000000000000000000000026", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        registry.recordHeartbeat(DeviceEventInstrumentationRegistry.SOURCE_QUIC_PROXY, clock.millis());
        DeviceEventQueryResult quicOnly = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(quicOnly, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(quicOnly, DeviceEventStage.QUIC));
        registry.recordHeartbeat(DeviceEventInstrumentationRegistry.SOURCE_TLS_FORWARDER, clock.millis());
        DeviceEventQueryResult both = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(both, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(both, DeviceEventStage.QUIC));
    }

    @Test
    void externalDroppedEventsAreAccountedInProgressAndSystemMarker() {
        DiagnosticRun run = run("run-000000000000000000000023", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        recorder.recordDroppedEvents("device-1", 4, "tls-forwarder");
        recorder.recordDroppedEvents("device-1", 0, "tls-forwarder");
        recorder.recordDroppedEvents("device-2", 9, "tls-forwarder");
        DiagnosticRunProgress progress = recorder.getProgress(run.getId());
        assertEquals(0, progress.getEvents());
        assertEquals(4, progress.getDropped());
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(4, result.getDropped());
        assertTrue(result.getAvailability().stream().anyMatch(a ->
                a.getStage() == DeviceEventStage.SYSTEM
                        && a.getAvailability() == DeviceEventAvailability.DROPPED
                        && Integer.valueOf(4).equals(a.getCount())));
        recorder.recordExternalEvent("device-1", DeviceEventStage.QUIC, "example.com", 443, "quic",
                null, "allowed", "quic-proxy", clock.instant());
        DeviceEventQueryResult afterEvent = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(4, afterEvent.getDropped());
        assertEquals(1, afterEvent.getEvents().size());
    }

    @Test
    void captureStateListenerAndActiveDeviceIdsTrackRunLifecycle() {
        java.util.concurrent.atomic.AtomicInteger notifications = new java.util.concurrent.atomic.AtomicInteger();
        recorder.setCaptureStateListener(notifications::incrementAndGet);
        assertTrue(recorder.getActiveDeviceIds().isEmpty());
        DiagnosticRun run = run("run-000000000000000000000024", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        assertEquals(Set.of("device-1"), recorder.getActiveDeviceIds());
        assertEquals(1, notifications.get());
        DiagnosticRun nonAnalysis = run("run-000000000000000000000025", "device-2", DiagnosticRunState.RUNNING,
                clock.instant());
        nonAnalysis.setTool("SYSTEM_INFO");
        recorder.onRunStarted(nonAnalysis);
        assertEquals(1, notifications.get());
        recorder.onRunFinished(run);
        assertTrue(recorder.getActiveDeviceIds().isEmpty());
        assertEquals(2, notifications.get());
        recorder.onRunStarted(run);
        recorder.onRunRemoved(run.getId());
        assertTrue(recorder.getActiveDeviceIds().isEmpty());
        assertEquals(4, notifications.get());
        recorder.onRunStarted(run);
        recorder.clearAll();
        assertTrue(recorder.getActiveDeviceIds().isEmpty());
        assertEquals(6, notifications.get());
    }

    private DeviceEventAvailability availabilityOfList(List<DeviceEventStageAvailability> availability,
                                                       DeviceEventStage stage) {
        return availability.stream()
                .filter(a -> a.getStage() == stage)
                .map(DeviceEventStageAvailability::getAvailability)
                .findFirst()
                .orElse(null);
    }

    @Test
    void markerAfterEndIsOrderedBehindBlockedFinalSnapshotAndNotOverwritten() throws Exception {
        DiagnosticRunStore spyStore = org.mockito.Mockito.spy(store);
        CountDownLatch replaceEntered = new CountDownLatch(1);
        CountDownLatch releaseReplace = new CountDownLatch(1);
        doAnswer(inv -> {
            replaceEntered.countDown();
            if (!releaseReplace.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("replace not released");
            }
            return inv.callRealMethod();
        }).when(spyStore).replaceEvents(anyString(), any(), any());
        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-marker-order-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(spyStore, mapper, clock, executor, 500, 2097152L, 500, 120L);
        DiagnosticRun run = run("run-000000000000000000000015", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(run);
        recorder.recordDnsQuery("device-1", "one.example", "A", "test");
        recorder.recordDnsQuery("device-1", "two.example", "A", "test");
        recorder.onRunFinished(run);
        assertTrue(replaceEntered.await(5, TimeUnit.SECONDS));
        DiagnosticRunMarker marker = new DiagnosticRunMarker("marker-1", clock.instant(), null, clock.instant());
        recorder.recordPlaybackMarker(run, marker);
        assertEquals(3, recorder.getProgress(run.getId()).getEvents());
        releaseReplace.countDown();
        assertTrue(recorder.flush());
        List<String> raw = store.listEventJson(run.getId());
        assertEquals(3, raw.size());
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(3, result.getEvents().size());
        assertEquals(DeviceEventStage.PLAYBACK_MARKER, result.getEvents().get(2).getStage());
        assertEquals(3L, result.getEvents().get(2).getSeq());
    }

    @Test
    void finalSnapshotQueueDropIsVisibleInRunProgressAndEventsResponse() throws Exception {
        DiagnosticRunStore blockingStore = mock(DiagnosticRunStore.class);
        CountDownLatch replaceEntered = new CountDownLatch(1);
        CountDownLatch releaseReplace = new CountDownLatch(1);
        List<String> replacedRuns = new java.util.concurrent.CopyOnWriteArrayList<>();
        doAnswer(inv -> {
            String runId = inv.getArgument(0);
            replacedRuns.add(runId);
            if ("run-000000000000000000000016".equals(runId)) {
                replaceEntered.countDown();
                if (!releaseReplace.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("replace not released");
                }
            }
            return null;
        }).when(blockingStore).replaceEvents(anyString(), any(), any());
        recorder.shutdown();
        executor.shutdownNow();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-recorder-final-drop-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(blockingStore, mapper, clock, executor,
                100, 2097152L, 500, 120L, 1);
        DiagnosticRun first = run("run-000000000000000000000016", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        DiagnosticRun second = run("run-000000000000000000000017", "device-2", DiagnosticRunState.RUNNING, clock.instant());
        DiagnosticRun third = run("run-000000000000000000000018", "device-3", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunStarted(first);
        recorder.recordDnsQuery("device-1", "first.example", "A", "test");
        recorder.onRunFinished(first);
        assertTrue(replaceEntered.await(5, TimeUnit.SECONDS));

        recorder.onRunStarted(second);
        recorder.recordDnsQuery("device-2", "second.example", "A", "test");
        recorder.onRunFinished(second);
        recorder.onRunStarted(third);
        recorder.recordDnsQuery("device-3", "third.example", "A", "test");
        recorder.onRunFinished(third);

        assertTrue(recorder.getPersistenceQueueDroppedCount() >= 1);
        DiagnosticRunProgress secondProgress = recorder.getProgress(second.getId());
        assertEquals(0, secondProgress.getEvents());
        assertEquals(1, secondProgress.getDropped());
        DeviceEventQueryResult secondEvents = recorder.queryEvents(second, 0, null, null, 100);
        assertEquals(0, secondEvents.getEvents().size());
        assertEquals(1, secondEvents.getDropped());

        releaseReplace.countDown();
        assertTrue(recorder.flush());
        assertTrue(replacedRuns.contains(first.getId()), "replaced=" + replacedRuns);
        assertTrue(replacedRuns.contains(third.getId()), "replaced=" + replacedRuns);
        assertFalse(replacedRuns.contains(second.getId()), "replaced=" + replacedRuns);
    }

    private DeviceEventAvailability availabilityOf(DeviceEventQueryResult result, DeviceEventStage stage) {
        return result.getAvailability().stream()
                .filter(a -> a.getStage() == stage)
                .map(DeviceEventStageAvailability::getAvailability)
                .findFirst()
                .orElse(null);
    }

    private long seqOf(String json) {
        try {
            return mapper.readTree(json).get("seq").asLong();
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
