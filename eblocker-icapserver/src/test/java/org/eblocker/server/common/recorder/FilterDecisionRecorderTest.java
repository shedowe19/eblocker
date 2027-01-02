package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.channel.embedded.EmbeddedChannel;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.blacklist.BlockedDomainLog;
import org.eblocker.server.common.blacklist.DomainBlockingService;
import org.eblocker.server.common.blacklist.RequestHandler;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.DomainRecordingDataSource;
import org.eblocker.server.common.data.JedisDomainRecordingDataSource;
import org.eblocker.server.common.diagnostics.DiagnosticRunStore;
import org.eblocker.server.common.service.DomainRecordingService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FilterDecisionRecorderTest {

    private static final String DEVICE_A = "device:aaaaaaaaaaaa";
    private static final String DEVICE_B = "device:bbbbbbbbbbbb";
    private static final Instant T0 = Instant.parse("2030-01-01T09:00:00Z");

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private ObjectMapper mapper;
    private MutableClock clock;
    private FilterDecisionStore store;
    private ExecutorService executor;
    private FilterDecisionRecorder recorder;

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
        clock = new MutableClock(T0);
        store = new FilterDecisionStore(pool, mapper, 86400L);
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "filter-decision-recorder-test");
            t.setDaemon(true);
            return t;
        });
        recorder = newRecorder(5000, 2097152L, 256, 200, 86400L);
    }

    @AfterEach
    void tearDown() {
        if (recorder != null) {
            recorder.shutdown();
        }
        if (executor != null) {
            executor.shutdownNow();
            try {
                executor.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    private FilterDecisionRecorder newRecorder(int maxEvents, long maxBytes, int queueCapacity,
                                                int ringEvents, long retentionSeconds) {
        if (recorder != null) {
            recorder.shutdown();
        }
        if (executor != null) {
            executor.shutdownNow();
            try {
                executor.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "filter-decision-recorder-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new FilterDecisionRecorder(new FilterDecisionStore(pool, mapper, retentionSeconds),
                mapper, clock, executor, maxEvents, maxBytes, queueCapacity, ringEvents, retentionSeconds);
        return recorder;
    }

    private static DeviceEventRule rule(String type, String ruleId, Integer listId) {
        return new DeviceEventRule(type, ruleId, listId, "Test list", 3);
    }

    private void record(FilterDecisionRecorder target, String deviceId, String targetHost, String decision) {
        target.recordDecision(deviceId, targetHost, "DNS", decision, rule("list", null, 7), null, "request-handler");
    }

    @Test
    void enforcesCountCapDropsOldestAndExposesDroppedCount() {
        newRecorder(3, 2097152L, 256, 200, 86400L);
        for (int i = 0; i < 5; i++) {
            clock.advanceMillis(1);
            record(recorder, DEVICE_A, "t" + i + ".example", i % 2 == 0 ? "blocked" : "allowed");
        }
        assertTrue(recorder.flush());
        FilterDecisionRecorder.DeviceReadResult result =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(60), T0.plusSeconds(600), 100);
        assertEquals(List.of(5L, 4L, 3L), result.events.stream().map(FilterDecisionEvent::getSeq).collect(Collectors.toList()));
        assertEquals(2, result.dropped);
        assertTrue(result.coverage.dropped >= 2);

        try (Jedis jedis = pool.getResource()) {
            List<String> raw = jedis.lrange(FilterDecisionStore.listKey(DEVICE_A), 0, -1);
            assertEquals(3, raw.size());
            assertTrue(jedis.pttl(FilterDecisionStore.listKey(DEVICE_A)) > 0);
            assertTrue(jedis.pttl(FilterDecisionStore.metaKey(DEVICE_A)) > 0);
            assertTrue(jedis.sismember(FilterDecisionStore.INDEX_KEY, DEVICE_A));
        }
    }

    @Test
    void leadingDotListTargetIsStoredNormalizedAndLegacyDottedRowsReadNormalized() throws Exception {
        record(recorder, DEVICE_A, ".list-alpha.example", "blocked");
        assertTrue(recorder.flush());
        FilterDecisionRecorder.DeviceReadResult result =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(60), T0.plusSeconds(600), 100);
        assertEquals(1, result.events.size());
        assertEquals("list-alpha.example", result.events.get(0).getTarget());
        try (Jedis jedis = pool.getResource()) {
            String raw = jedis.lindex(FilterDecisionStore.listKey(DEVICE_A), 0);
            assertTrue(raw.contains("\"target\":\"list-alpha.example\""), raw);
            assertFalse(raw.contains("\".list-alpha.example\""), raw);
        }

        String legacy = "{\"v\":1,\"seq\":2,\"ts\":\"2030-01-01T09:00:01Z\","
                + "\"deviceId\":\"" + DEVICE_B + "\",\"target\":\".legacy.example\","
                + "\"layer\":\"DNS\",\"source\":\"request-handler\",\"decision\":\"blocked\","
                + "\"rule\":{\"type\":\"list\",\"ruleId\":null,\"listId\":7,"
                + "\"listName\":\"Test list\",\"profileId\":3},\"ruleScope\":null}";
        try (Jedis jedis = pool.getResource()) {
            jedis.rpush(FilterDecisionStore.listKey(DEVICE_B), legacy);
        }
        FilterDecisionRecorder.DeviceReadResult legacyResult =
                recorder.readDeviceEvents(DEVICE_B, T0.minusSeconds(60), T0.plusSeconds(600), 100);
        assertEquals(1, legacyResult.events.size());
        assertEquals("legacy.example", legacyResult.events.get(0).getTarget());
    }

    @Test
    void requestHandlerHookStoresLeadingDotHostnameFilterMatchNormalized() {
        Device device = new Device();
        device.setId(DEVICE_A);
        device.setOperatingUser(1);
        device.setDomainRecordingEnabled(true);
        device.setIpAddresses(Collections.singletonList(IpAddress.parse("10.10.10.99")));
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceByIp(IpAddress.parse("10.10.10.99"))).thenReturn(device);
        DomainBlockingService blockingService = mock(DomainBlockingService.class);
        when(blockingService.isBlocked(any(Device.class), anyString()))
                .thenReturn(new DomainBlockingService.Decision(true, ".list-alpha.example", 1, 100, 1,
                        "target", "list", null, null));
        RequestHandler handler = new RequestHandler(mock(BlockedDomainLog.class), blockingService,
                deviceService, mock(FilterStatisticsService.class), mock(DomainRecordingService.class),
                null, recorder);
        EmbeddedChannel channel = new EmbeddedChannel(handler);
        channel.writeInbound("10.10.10.99 dns list-alpha.example -");
        String response = (String) channel.readOutbound();
        assertNotNull(response);
        assertEquals("OK message=1,100,.list-alpha.example,1,target", response.trim());
        channel.finish();

        assertTrue(recorder.flush());
        FilterDecisionRecorder.DeviceReadResult result =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(60), T0.plusSeconds(600), 100);
        assertEquals(1, result.events.size());
        FilterDecisionEvent event = result.events.get(0);
        assertEquals("list-alpha.example", event.getTarget());
        assertEquals("DNS", event.getLayer());
        assertEquals("list", event.getRule().getType());
        assertEquals(100, event.getRule().getListId());
    }

    @Test
    void enforcesByteCapDropsOldestNeverExceedingCap() throws Exception {
        newRecorder(5000, 900L, 256, 200, 86400L);
        for (int i = 0; i < 20; i++) {
            clock.advanceMillis(1);
            record(recorder, DEVICE_A, "very-long-hostname-" + i + ".example", "blocked");
        }
        assertTrue(recorder.flush());
        FilterDecisionRecorder.DeviceReadResult result =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(60), T0.plusSeconds(600), 100);
        assertTrue(result.events.size() < 20, "byte cap should drop events");
        assertTrue(result.dropped > 0);
        assertFalse(result.events.isEmpty());
        long lastSeq = result.events.get(0).getSeq();
        assertEquals(20L, lastSeq);
        try (Jedis jedis = pool.getResource()) {
            List<String> raw = jedis.lrange(FilterDecisionStore.listKey(DEVICE_A), 0, -1);
            int totalBytes = 0;
            for (String json : raw) {
                totalBytes += json.getBytes(StandardCharsets.UTF_8).length;
            }
            assertTrue(totalBytes <= 900, "retained bytes " + totalBytes + " exceed cap");
            assertEquals(20, raw.size() + result.dropped);
        }
    }

    @Test
    void trimsEventsOlderThanRetentionAndRefreshesTtl() {
        newRecorder(5000, 2097152L, 256, 200, 3600L);
        Instant start = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        clock.setInstant(start);
        record(recorder, DEVICE_A, "old.example", "blocked");
        assertTrue(recorder.flush());
        clock.setInstant(start.plusSeconds(3601));
        record(recorder, DEVICE_A, "new.example", "allowed");
        assertTrue(recorder.flush());
        FilterDecisionRecorder.DeviceReadResult result =
                recorder.readDeviceEvents(DEVICE_A, start.minusSeconds(60), start.plusSeconds(7200), 100);
        assertEquals(1, result.events.size());
        assertEquals("new.example", result.events.get(0).getTarget());
        assertEquals("allowed", result.events.get(0).getDecision());
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.pttl(FilterDecisionStore.listKey(DEVICE_A));
            assertTrue(ttl > 0 && ttl <= 7_200_000L + 5_000L, "unexpected ttl " + ttl);
            assertNotNull(jedis.get(FilterDecisionStore.metaKey(DEVICE_A)));
        }
    }

    @Test
    void devicesAreIsolatedAndNewestFirst() {
        clock.setInstant(T0);
        record(recorder, DEVICE_A, "a.example", "blocked");
        clock.setInstant(T0.plusMillis(5));
        record(recorder, DEVICE_B, "b.example", "allowed");
        clock.setInstant(T0.plusMillis(10));
        record(recorder, DEVICE_A, "a2.example", "allowed");
        assertTrue(recorder.flush());

        FilterDecisionRecorder.DeviceReadResult a =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
        FilterDecisionRecorder.DeviceReadResult b =
                recorder.readDeviceEvents(DEVICE_B, T0.minusSeconds(1), T0.plusSeconds(10), 100);
        assertEquals(List.of("a2.example", "a.example"),
                a.events.stream().map(FilterDecisionEvent::getTarget).collect(Collectors.toList()));
        assertEquals(List.of("b.example"),
                b.events.stream().map(FilterDecisionEvent::getTarget).collect(Collectors.toList()));
        try (Jedis jedis = pool.getResource()) {
            List<FilterDecisionEvent> storedA = jedis.lrange(FilterDecisionStore.listKey(DEVICE_A), 0, -1)
                    .stream().map(this::decode).collect(Collectors.toList());
            assertEquals(List.of("a2.example", "a.example"),
                    storedA.stream().map(FilterDecisionEvent::getTarget).collect(Collectors.toList()));
        }
    }

    @Test
    void mergesInMemoryAndPersistedWithoutDuplicatesBeforeAndAfterFlush() {
        record(recorder, DEVICE_A, "one.example", "blocked");
        FilterDecisionRecorder.DeviceReadResult inMemory =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
        assertEquals(1, inMemory.events.size());
        assertTrue(recorder.flush());
        FilterDecisionRecorder.DeviceReadResult persisted =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
        assertEquals(1, persisted.events.size());
        assertEquals(1L, persisted.events.get(0).getSeq());
        clock.advanceMillis(5);
        record(recorder, DEVICE_A, "two.example", "allowed");
        FilterDecisionRecorder.DeviceReadResult merged =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
        assertEquals(2, merged.events.size());
        assertEquals(List.of("two.example", "one.example"),
                merged.events.stream().map(FilterDecisionEvent::getTarget).collect(Collectors.toList()));
        assertTrue(recorder.flush());
    }

    @Test
    void queueOverflowDropsIncomingEventsFailOpenAndCountsThem() {
        AtomicReference<Runnable> worker = new AtomicReference<>();
        FilterDecisionRecorder blocked = new FilterDecisionRecorder(store, mapper, clock,
                worker::set, 5000, 2097152L, 2, 200, 86400L);
        try {
            for (int i = 0; i < 5; i++) {
                record(blocked, DEVICE_A, "q" + i + ".example", "blocked");
            }
            FilterDecisionRecorder.DeviceReadResult result =
                    blocked.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
            assertEquals(2, result.events.size());
            assertEquals(3, result.dropped);
        } finally {
            blocked.shutdown();
        }
    }

    @Test
    void invalidInputAndOversizedEventAreDroppedFailOpen() {
        newRecorder(5000, 300L, 256, 200, 86400L);
        record(recorder, DEVICE_A, "https://user:secret@bad host/secret", "blocked");
        for (int i = 0; i < 5; i++) {
            record(recorder, DEVICE_A, "oversized-" + "x".repeat(80) + ".example", "blocked");
        }
        FilterDecisionRecorder.DeviceReadResult result =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
        assertTrue(result.events.isEmpty());
        assertTrue(result.dropped > 0);
    }

    @Test
    void failedRedisWriteKeepsEventsInMemoryAndRetriesWithoutCrash() {
        FilterDecisionStore failing = mock(FilterDecisionStore.class);
        Mockito.when(failing.getRetentionSeconds()).thenReturn(86400L);
        Mockito.when(failing.loadBootstrap(any())).thenReturn(new FilterDecisionStore.Bootstrap(0L, 0L, false));
        doThrow(new RuntimeException("REDIS_DOWN")).doAnswer(inv -> null)
                .when(failing).appendBatch(any(), anyLong(), anyList(), anyInt(), anyLong(), anyLong(), any());
        Mockito.when(failing.readEvents(any(), any(), any(), anyInt()))
                .thenAnswer(inv -> new FilterDecisionStore.ReadResult(Collections.emptyList(), null, false, false));
        ExecutorService failingExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "filter-decision-retry-test");
            t.setDaemon(true);
            return t;
        });
        FilterDecisionRecorder withFailingStore = new FilterDecisionRecorder(failing, mapper, clock, failingExecutor,
                5000, 2097152L, 256, 200, 86400L);
        try {
            record(withFailingStore, DEVICE_A, "retry.example", "blocked");
            assertTrue(withFailingStore.flush(3000L));
            FilterDecisionRecorder.DeviceReadResult result =
                    withFailingStore.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
            assertEquals(1, result.events.size());
            assertEquals(0, result.dropped);
        } finally {
            withFailingStore.shutdown();
            failingExecutor.shutdownNow();
        }
    }

    @Test
    void redisReadFailureReturnsEmptyWithFailedMarkerInsteadOfThrowing() {
        FilterDecisionStore failing = mock(FilterDecisionStore.class);
        Mockito.when(failing.getRetentionSeconds()).thenReturn(86400L);
        Mockito.when(failing.loadBootstrap(any())).thenReturn(new FilterDecisionStore.Bootstrap(0L, 0L, false));
        Mockito.when(failing.readEvents(any(), any(), any(), anyInt()))
                .thenReturn(new FilterDecisionStore.ReadResult(Collections.emptyList(), null, true, false));
        ExecutorService readExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "filter-decision-read-failure-test");
            t.setDaemon(true);
            return t;
        });
        FilterDecisionRecorder withFailingStore = new FilterDecisionRecorder(failing, mapper, clock, readExecutor,
                5000, 2097152L, 256, 200, 86400L);
        try {
            FilterDecisionRecorder.DeviceReadResult result =
                    withFailingStore.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
            assertTrue(result.storeFailed);
            assertTrue(result.events.isEmpty());
        } finally {
            withFailingStore.shutdown();
            readExecutor.shutdownNow();
        }
    }

    @Test
    void restartReloadsPersistedEventsAndContinuesSequence() throws Exception {
        record(recorder, DEVICE_A, "persisted.example", "blocked");
        assertTrue(recorder.flush());
        recorder.shutdown();
        executor.shutdownNow();
        assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS));

        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "filter-decision-recorder-restart-test");
            t.setDaemon(true);
            return t;
        });
        FilterDecisionStore newStore = new FilterDecisionStore(pool, mapper, 86400L);
        recorder = new FilterDecisionRecorder(newStore, mapper, clock, executor,
                5000, 2097152L, 256, 200, 86400L);
        clock.advanceMillis(5);
        record(recorder, DEVICE_A, "after-restart.example", "allowed");
        assertTrue(recorder.flush());
        FilterDecisionRecorder.DeviceReadResult result =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
        assertEquals(2, result.events.size());
        assertEquals(1L, result.events.get(1).getSeq());
        assertTrue(result.events.get(0).getSeq() > 1L);
        assertEquals("after-restart.example", result.events.get(0).getTarget());
    }

    @Test
    void restoresPersistedEpochAfterPurgeAndRestartAndKeepsPersistingAcrossTtlExpiry() throws Exception {
        clock.setInstant(T0);
        record(recorder, DEVICE_A, "before-purge.example", "blocked");
        assertTrue(recorder.flush());
        recorder.purgeDevice(DEVICE_A);
        record(recorder, DEVICE_A, "after-purge.example", "blocked");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            assertEquals(1L, jedis.llen(FilterDecisionStore.listKey(DEVICE_A)));
            assertTrue(jedis.get(FilterDecisionStore.metaKey(DEVICE_A)).contains("\"epoch\":1"));
        }

        // Restart: persisted epoch must be restored so later appends are not skipped.
        recorder.shutdown();
        executor.shutdownNow();
        assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS));
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "filter-decision-epoch-restart-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new FilterDecisionRecorder(new FilterDecisionStore(pool, mapper, 86400L),
                mapper, clock, executor, 5000, 2097152L, 256, 200, 86400L);
        clock.advanceMillis(1000);
        record(recorder, DEVICE_A, "after-restart.example", "allowed");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            assertEquals(2L, jedis.llen(FilterDecisionStore.listKey(DEVICE_A)));
            assertTrue(jedis.get(FilterDecisionStore.metaKey(DEVICE_A)).contains("\"epoch\":1"));
            assertTrue(jedis.pttl(FilterDecisionStore.listKey(DEVICE_A)) > 0);
            assertTrue(jedis.pttl(FilterDecisionStore.metaKey(DEVICE_A)) > 0);
            List<String> raw = jedis.lrange(FilterDecisionStore.listKey(DEVICE_A), 0, -1);
            assertTrue(raw.stream().anyMatch(json -> json.contains("after-restart.example")));
        }

        // Simulate TTL expiry of the keys, then a restart: fresh state persists normally.
        try (Jedis jedis = pool.getResource()) {
            jedis.del(FilterDecisionStore.listKey(DEVICE_A), FilterDecisionStore.metaKey(DEVICE_A));
        }
        recorder.shutdown();
        executor.shutdownNow();
        assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS));
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "filter-decision-epoch-expiry-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new FilterDecisionRecorder(new FilterDecisionStore(pool, mapper, 86400L),
                mapper, clock, executor, 5000, 2097152L, 256, 200, 86400L);
        record(recorder, DEVICE_A, "after-expiry.example", "blocked");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            assertEquals(1L, jedis.llen(FilterDecisionStore.listKey(DEVICE_A)));
            assertTrue(jedis.get(FilterDecisionStore.metaKey(DEVICE_A)).contains("\"epoch\":0"));
        }
    }

    @Test
    void purgeDeviceDeletesKeysAndStaleQueuedBatchCannotResurrectThem() throws Exception {
        AtomicReference<Runnable> worker = new AtomicReference<>();
        FilterDecisionRecorder blocked = new FilterDecisionRecorder(store, mapper, clock,
                worker::set, 5000, 2097152L, 256, 200, 86400L);
        try {
            record(blocked, DEVICE_A, "stale.example", "blocked");
            blocked.purgeDevice(DEVICE_A);
            CountDownLatch done = new CountDownLatch(1);
            Thread thread = new Thread(() -> {
                try {
                    worker.get().run();
                } finally {
                    done.countDown();
                }
            });
            thread.setDaemon(true);
            thread.start();
            // The stale queued item is processed and skipped; the worker then idles.
            blocked.shutdown();
            assertTrue(done.await(2, TimeUnit.SECONDS));
            try (Jedis jedis = pool.getResource()) {
                assertFalse(jedis.exists(FilterDecisionStore.listKey(DEVICE_A)));
                assertFalse(jedis.exists(FilterDecisionStore.metaKey(DEVICE_A)));
                assertFalse(jedis.sismember(FilterDecisionStore.INDEX_KEY, DEVICE_A));
            }
            FilterDecisionRecorder.DeviceReadResult result =
                    blocked.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
            assertTrue(result.events.isEmpty());
        } finally {
            blocked.shutdown();
        }
    }

    @Test
    void deviceDeleteListenerPurgesDeviceDataAndPostPurgeWritesCannotRecreateKeys() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device = new Device();
        device.setId(DEVICE_A);
        device.setEnabled(true);
        device.setDomainRecordingEnabled(true);
        when(deviceService.getDeviceById(DEVICE_A)).thenReturn(device);
        AtomicReference<DeviceService.DeviceChangeListener> listener = new AtomicReference<>();
        doAnswer(inv -> {
            listener.set(inv.getArgument(0));
            return null;
        }).when(deviceService).addListener(any(DeviceService.DeviceChangeListener.class));
        recorder.setDeviceService(deviceService);
        recorder.init();
        recorder.init();
        verify(deviceService, times(1)).addListener(any(DeviceService.DeviceChangeListener.class));
        assertNotNull(listener.get());
        record(recorder, DEVICE_A, "deleted.example", "blocked");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            assertEquals(1L, jedis.llen(FilterDecisionStore.listKey(DEVICE_A)),
                    "precondition: event persisted before delete");
            assertTrue(jedis.sismember(FilterDecisionStore.INDEX_KEY, DEVICE_A));
        }
        when(deviceService.getDeviceById(DEVICE_A)).thenReturn(null);
        listener.get().onDelete(device);
        try (Jedis jedis = pool.getResource()) {
            assertFalse(jedis.exists(FilterDecisionStore.listKey(DEVICE_A)));
            assertFalse(jedis.exists(FilterDecisionStore.metaKey(DEVICE_A)));
            assertFalse(jedis.sismember(FilterDecisionStore.INDEX_KEY, DEVICE_A));
        }

        // A queued/late write after purge for the deleted device must not
        // recreate pf:decisions keys.
        record(recorder, DEVICE_A, "post-delete.example", "blocked");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            assertFalse(jedis.exists(FilterDecisionStore.listKey(DEVICE_A)));
            assertFalse(jedis.exists(FilterDecisionStore.metaKey(DEVICE_A)));
            assertFalse(jedis.sismember(FilterDecisionStore.INDEX_KEY, DEVICE_A));
        }
        assertTrue(recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100)
                .events.isEmpty());

        // Re-adding a real enabled/recording device may persist again.
        when(deviceService.getDeviceById(DEVICE_A)).thenReturn(device);
        record(recorder, DEVICE_A, "re-added.example", "blocked");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            assertEquals(1L, jedis.llen(FilterDecisionStore.listKey(DEVICE_A)));
        }
    }

    @Test
    void deviceResetListenerPurgesDecisionKeysAndIndex() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device = new Device();
        device.setId(DEVICE_A);
        device.setEnabled(true);
        device.setDomainRecordingEnabled(true);
        when(deviceService.getDeviceById(DEVICE_A)).thenReturn(device);
        AtomicReference<DeviceService.DeviceChangeListener> listener = new AtomicReference<>();
        doAnswer(inv -> {
            listener.set(inv.getArgument(0));
            return null;
        }).when(deviceService).addListener(any(DeviceService.DeviceChangeListener.class));
        recorder.setDeviceService(deviceService);
        recorder.init();
        assertNotNull(listener.get());
        record(recorder, DEVICE_A, "reset.example", "blocked");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            assertEquals(1L, jedis.llen(FilterDecisionStore.listKey(DEVICE_A)));
            assertTrue(jedis.exists(FilterDecisionStore.metaKey(DEVICE_A)));
            assertTrue(jedis.sismember(FilterDecisionStore.INDEX_KEY, DEVICE_A));
        }
        Device resetDevice = new Device();
        resetDevice.setId(DEVICE_A);
        listener.get().onReset(resetDevice);
        try (Jedis jedis = pool.getResource()) {
            assertFalse(jedis.exists(FilterDecisionStore.listKey(DEVICE_A)));
            assertFalse(jedis.exists(FilterDecisionStore.metaKey(DEVICE_A)));
            assertFalse(jedis.sismember(FilterDecisionStore.INDEX_KEY, DEVICE_A));
        }
        assertTrue(recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100)
                .events.isEmpty());
    }

    @Test
    void recordDecisionRequiresEnabledRecordingDeviceWhenDeviceServiceIsWired() {
        DeviceService deviceService = mock(DeviceService.class);
        Device device = new Device();
        device.setId(DEVICE_A);
        device.setEnabled(true);
        device.setDomainRecordingEnabled(false);
        when(deviceService.getDeviceById(DEVICE_A)).thenReturn(device);
        recorder.setDeviceService(deviceService);

        record(recorder, DEVICE_A, "recording-off.example", "blocked");
        assertTrue(recorder.flush());
        assertTrue(recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100)
                .events.isEmpty());

        device.setDomainRecordingEnabled(true);
        device.setEnabled(false);
        record(recorder, DEVICE_A, "disabled.example", "blocked");
        assertTrue(recorder.flush());
        assertTrue(recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100)
                .events.isEmpty());

        when(deviceService.getDeviceById(DEVICE_A)).thenReturn(null);
        device.setEnabled(true);
        record(recorder, DEVICE_A, "deleted.example", "blocked");
        assertTrue(recorder.flush());
        assertTrue(recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100)
                .events.isEmpty());
        try (Jedis jedis = pool.getResource()) {
            assertFalse(jedis.exists(FilterDecisionStore.listKey(DEVICE_A)));
            assertFalse(jedis.exists(FilterDecisionStore.metaKey(DEVICE_A)));
        }

        when(deviceService.getDeviceById(DEVICE_A)).thenReturn(device);
        record(recorder, DEVICE_A, "recordable.example", "blocked");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            assertEquals(1L, jedis.llen(FilterDecisionStore.listKey(DEVICE_A)));
        }
    }

    @Test
    void recordedDroppedEventsAreFlushedIntoMetadataWithoutInventingRows() throws Exception {
        recorder.recordDroppedEvents(DEVICE_A, 3);
        assertTrue(recorder.flush());
        FilterDecisionRecorder.DeviceReadResult result =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
        assertTrue(result.events.isEmpty());
        assertEquals(3L, result.dropped);
        assertEquals(3L, result.coverage.dropped);
        assertEquals(3L, recorder.getDeviceCoverage(DEVICE_A).dropped);
        try (Jedis jedis = pool.getResource()) {
            assertEquals(0L, jedis.llen(FilterDecisionStore.listKey(DEVICE_A)));
            assertTrue(jedis.get(FilterDecisionStore.metaKey(DEVICE_A)).contains("\"dropped\":3"));
        }
        recorder.recordDroppedEvents(DEVICE_A, 2);
        assertTrue(recorder.flush());
        assertEquals(5L, recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100).dropped);
    }

    @Test
    void developerModeClearOnlyTouchesAnalysisKeysAndDashboardResetLeavesDecisionsIntact() {
        record(recorder, DEVICE_A, "kept.example", "blocked");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            jedis.set("analysis:run:test", "{}");
            jedis.set("recorded_domains:keep:1", "{}");
        }
        DiagnosticRunStore runStore = new DiagnosticRunStore(pool, mapper);
        runStore.deleteAll();
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:test"));
            assertNotNull(jedis.get("recorded_domains:keep:1"));
            assertTrue(jedis.llen(FilterDecisionStore.listKey(DEVICE_A)) > 0);
        }
        // Dashboard view reset uses recorded_domains bins and must not touch pf:decisions.
        DomainRecordingDataSource recordingDataSource = new JedisDomainRecordingDataSource(pool, mapper, 86400L);
        DomainRequestRecorder domainRequestRecorder = new DomainRequestRecorder(3600L, recordingDataSource, clock);
        domainRequestRecorder.recordRequest(DEVICE_A, "kept.example", true, false);
        domainRequestRecorder.resetRecording(DEVICE_A);
        FilterDecisionRecorder.DeviceReadResult result =
                recorder.readDeviceEvents(DEVICE_A, T0.minusSeconds(1), T0.plusSeconds(10), 100);
        assertEquals(1, result.events.size());
        assertEquals("kept.example", result.events.get(0).getTarget());
        // pf key prefix must never collide with analysis:*.
        try (Jedis jedis = pool.getResource()) {
            Set<String> pfKeys = jedis.keys("pf:decisions:*");
            assertFalse(pfKeys.isEmpty());
            for (String key : pfKeys) {
                assertFalse(key.startsWith("analysis:"));
            }
        }
    }

    @Test
    void deleteAllRemovesOnlyPersonalFirewallDecisionKeys() {
        record(recorder, DEVICE_A, "a.example", "blocked");
        record(recorder, DEVICE_B, "b.example", "allowed");
        assertTrue(recorder.flush());
        try (Jedis jedis = pool.getResource()) {
            jedis.set("analysis:run:keep", "{}");
            jedis.set("recorded_domains:keep:1", "{}");
            jedis.set("pf:other", "keep");
        }
        store.deleteAll();
        try (Jedis jedis = pool.getResource()) {
            assertFalse(jedis.exists(FilterDecisionStore.listKey(DEVICE_A)));
            assertFalse(jedis.exists(FilterDecisionStore.listKey(DEVICE_B)));
            assertFalse(jedis.exists(FilterDecisionStore.metaKey(DEVICE_A)));
            assertFalse(jedis.exists(FilterDecisionStore.INDEX_KEY));
            assertNotNull(jedis.get("analysis:run:keep"));
            assertNotNull(jedis.get("recorded_domains:keep:1"));
            assertNotNull(jedis.get("pf:other"));
        }
    }

    private FilterDecisionEvent decode(String json) {
        try {
            return mapper.readValue(json, FilterDecisionEvent.class);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void setInstant(Instant instant) {
            this.instant = instant;
        }

        void advanceMillis(long millis) {
            this.instant = this.instant.plusMillis(millis);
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
