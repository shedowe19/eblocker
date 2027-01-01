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

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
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
    void preRollExistsOnlyWhilePreparingIsBoundedPerDeviceAndMergesIntoRun() {
        smallRecorder(5000, 2097152L, 2);
        DiagnosticRun run = run("run-000000000000000000000003", "device-1", DiagnosticRunState.PENDING, clock.instant());
        assertFalse(recorder.isCapturingDevice("device-1"));
        recorder.onRunPreparing(run);
        assertTrue(recorder.isCapturingDevice("device-1"));
        assertFalse(recorder.isCapturingDevice("device-2"));

        recorder.recordDnsQuery("device-1", "one.example", "A", "test");
        recorder.recordDnsQuery("device-2", "unrelated.example", "A", "test");
        recorder.recordDnsQuery("device-1", "two.example", "A", "test");
        recorder.recordDnsQuery("device-1", "three.example", "A", "test");
        assertEquals(0, recorder.queryEvents(run, 0, null, null, 10).getEvents().size());
        assertTrue(recorder.getProgress(run.getId()).getDropped() >= 1);

        run.setState(DiagnosticRunState.RUNNING);
        recorder.onRunStarted(run);
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 10);
        assertEquals(2, result.getEvents().size());
        assertEquals(List.of(1L, 2L), result.getEvents().stream().map(DeviceEvent::getSeq).collect(Collectors.toList()));
        assertEquals("two.example", result.getEvents().get(0).getDomain());
        assertEquals("three.example", result.getEvents().get(1).getDomain());
        assertEquals(run.getId(), result.getEvents().get(0).getRunId());
        assertEquals("device-1", result.getEvents().get(0).getDeviceId());
        assertTrue(result.getDropped() >= 1);
        assertTrue(result.getEvents().stream().noneMatch(e -> "unrelated.example".equals(e.getDomain())));

        recorder.recordDnsQuery("device-1", "four.example", "A", "test");
        assertEquals(3, recorder.queryEvents(run, 0, null, null, 10).getEvents().size());

        recorder.onRunFinished(run);
        assertFalse(recorder.isCapturingDevice("device-1"));
        recorder.recordDnsQuery("device-1", "after-finish.example", "A", "test");
        DeviceEventQueryResult afterFinish = recorder.queryEvents(run, 0, null, null, 10);
        assertEquals(3, afterFinish.getEvents().size());
        assertTrue(afterFinish.getEvents().stream().noneMatch(e -> "after-finish.example".equals(e.getDomain())));
    }

    @Test
    void preRollWindowDropsEventsOlderThanPreRollAtMerge() {
        smallRecorder(5000, 2097152L, 500);
        DiagnosticRun run = run("run-000000000000000000000004", "device-1", DiagnosticRunState.PENDING, clock.instant());
        recorder.onRunPreparing(run);
        recorder.recordDnsQuery("device-1", "old.example", "A", "test");
        clock.advanceSeconds(121);
        run.setStartedAt(clock.instant());
        run.setEndsAt(clock.instant().plusSeconds(600));
        run.setExpiresAt(clock.instant().plusSeconds(3660));
        run.setState(DiagnosticRunState.RUNNING);
        recorder.onRunStarted(run);
        assertEquals(0, recorder.queryEvents(run, 0, null, null, 10).getEvents().size());

        recorder.recordDnsQuery("device-1", "fresh.example", "A", "test");
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 10);
        assertEquals(1, result.getEvents().size());
        assertEquals("fresh.example", result.getEvents().get(0).getDomain());
    }

    @Test
    void preRollIsIgnoredForWrongToolOrNonPendingRun() {
        DiagnosticRun doctor = run("run-000000000000000000000005", "device-1", DiagnosticRunState.PENDING, clock.instant());
        doctor.setTool("DOCTOR_DIAGNOSIS");
        recorder.onRunPreparing(doctor);
        assertFalse(recorder.isCapturingDevice("device-1"));

        DiagnosticRun running = run("run-000000000000000000000006", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        recorder.onRunPreparing(running);
        assertFalse(recorder.isCapturingDevice("device-1"));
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
                .appendEvent(anyString(), anyString(), anyInt(), any());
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
    void nonDeviceAnalysisRunHasEmptyAvailability() {
        DiagnosticRun run = run("run-000000000000000000000013", "device-1", DiagnosticRunState.RUNNING, clock.instant());
        run.setTool("DOCTOR_DIAGNOSIS");
        recorder.onRunStarted(run);
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 10);
        assertTrue(result.getAvailability().isEmpty());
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
