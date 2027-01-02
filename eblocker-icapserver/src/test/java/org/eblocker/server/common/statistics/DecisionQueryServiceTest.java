package org.eblocker.server.common.statistics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.blocker.BlockerIdTypeIdCache;
import org.eblocker.server.common.blocker.BlockerService;
import org.eblocker.server.common.blocker.Type;
import org.eblocker.server.common.blocker.TypeId;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.diagnostics.RuleReferenceResolver;
import org.eblocker.server.common.recorder.DeviceEventInstrumentationRegistry;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.recorder.FilterDecisionEvent;
import org.eblocker.server.common.recorder.FilterDecisionRecorder;
import org.eblocker.server.common.recorder.FilterDecisionStore;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.function.Function;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DecisionQueryServiceTest {

    private static final String DEVICE_A = "device:aaaaaaaaaaaa";
    private static final String DEVICE_B = "device:bbbbbbbbbbbb";
    private static final String DEVICE_C = "device:cccccccccccc";
    private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");
    private static final long RETENTION = 86400L;

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private ObjectMapper mapper;
    private MutableClock clock;
    private Map<String, Device> devices;
    private DeviceService deviceService;
    private AnalysisWindow analysisWindow;
    private FilterDecisionStore store;
    private ExecutorService executor;
    private FilterDecisionRecorder recorder;
    private RuleReferenceResolver resolver;
    private BlockerService blockerService;
    private BlockerIdTypeIdCache blockerIdCache;
    private Set<TypeId> builtInBlockerLists;
    private Map<TypeId, Integer> definitionBackedBlockerIds;
    private DecisionQueryService service;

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
        clock = new MutableClock(NOW);
        devices = new LinkedHashMap<>();
        devices.put(DEVICE_A, device(DEVICE_A, "Living Room", true));
        devices.put(DEVICE_B, device(DEVICE_B, "Kitchen", true));
        devices.put(DEVICE_C, device(DEVICE_C, "Disabled", false));
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(any())).thenAnswer(inv -> devices.get(inv.getArgument(0)));
        when(deviceService.getDevices(false)).thenAnswer(inv -> new ArrayList<>(devices.values()));
        analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> NOW.minus(Duration.ofDays(3)),
                devices::containsKey);
        store = new FilterDecisionStore(pool, mapper, RETENTION);
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "decision-query-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new FilterDecisionRecorder(store, mapper, clock, executor,
                5000, 2097152L, 256, 200, RETENTION);
        resolver = mock(RuleReferenceResolver.class);
        when(resolver.resolve(any(), org.mockito.ArgumentMatchers.nullable(String.class))).thenAnswer(inv -> {
            DeviceEventRule rule = inv.getArgument(0);
            if (rule == null) {
                return null;
            }
            String type = rule.getType() != null ? rule.getType() : "none";
            if ("none".equals(type)) {
                return new RuleReferenceResolver.RuleResolution("none", null, null, rule.getProfileId(),
                        null, null, null, null, null, null, "no_rule", false, null);
            }
            if ("list".equals(type)) {
                return new RuleReferenceResolver.RuleResolution("list", null, rule.getListId(), rule.getProfileId(),
                        rule.getListName(), "domainBlacklistService", true, true, true, null,
                        "not_verifiable", false, null);
            }
            return new RuleReferenceResolver.RuleResolution(type, rule.getRuleId(), rule.getListId(),
                    rule.getProfileId(), rule.getListName(), "filterManager", true, true, true, true,
                    "verified_present", false, null);
        });
        blockerIdCache = new BlockerIdTypeIdCache();
        builtInBlockerLists = new HashSet<>();
        builtInBlockerLists.add(new TypeId(Type.DOMAIN, 7));
        builtInBlockerLists.add(new TypeId(Type.PATTERN, 9));
        definitionBackedBlockerIds = new HashMap<>();
        definitionBackedBlockerIds.put(new TypeId(Type.DOMAIN, 1149), 3);
        definitionBackedBlockerIds.put(new TypeId(Type.PATTERN, 200), 1002);
        blockerService = mock(BlockerService.class);
        when(blockerService.blockerIdLookup()).thenAnswer(inv -> {
            Function<TypeId, Integer> lookup = typeId -> {
                Integer definitionId = definitionBackedBlockerIds.get(typeId);
                if (definitionId != null) {
                    return definitionId;
                }
                return builtInBlockerLists.contains(typeId) ? blockerIdCache.getId(typeId) : null;
            };
            return lookup;
        });
        service = new DecisionQueryService(clock, analysisWindow, deviceService, recorder, resolver,
                blockerService, RETENTION, DecisionQueryService.DEFAULT_SCAN_BUDGET);
    }

    @AfterEach
    void tearDown() {
        if (recorder != null) {
            recorder.shutdown();
        }
        if (executor != null) {
            executor.shutdownNow();
            try {
                executor.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    private static Device device(String id, String name, boolean recording) {
        Device device = new Device();
        device.setId(id);
        device.setName(name);
        device.setDomainRecordingEnabled(recording);
        return device;
    }

    private void recordAt(Instant ts, String deviceId, String target, String layer, String decision,
                          DeviceEventRule rule, String scope) {
        clock.setInstant(ts);
        recorder.recordDecision(deviceId, target, layer, decision, rule, scope, "test");
        clock.setInstant(NOW);
    }

    private void recordAt(Instant ts, String deviceId, String target, String layer, String decision) {
        recordAt(ts, deviceId, target, layer, decision, nullRule(), null);
    }

    private void recordConnectionAt(Instant ts, String deviceId, String target, String layer,
                                    String decision, String source) {
        clock.setInstant(ts);
        recorder.recordDecision(deviceId, target, layer, decision, nullRule(), null, source,
                FilterDecisionEvent.KIND_CONNECTION);
        clock.setInstant(NOW);
    }

    private static DeviceEventRule nullRule() {
        return new DeviceEventRule("none", null, null, null, null);
    }

    private static DeviceEventRule listRule(Integer listId) {
        return new DeviceEventRule("list", null, listId, "Stored list name", 2);
    }

    @Test
    void classifiesMixedTimeAsPartialAndStageMixAsBlocked() {
        Instant t0 = NOW.minus(Duration.ofMinutes(30));
        recordAt(t0.plusSeconds(1), DEVICE_A, "mix.example", "DNS", "blocked", listRule(7), null);
        recordAt(t0.plusSeconds(2), DEVICE_A, "mix.example", "DNS", "allowed", listRule(7), null);
        recordAt(t0.plusSeconds(3), DEVICE_A, "stage.example", "ACL", "allowed", nullRule(), null);
        recordAt(t0.plusSeconds(4), DEVICE_A, "stage.example", "PATTERN", "blocked",
                new DeviceEventRule("pattern", "||stage.example^", 9, "Patterns", 3), null);
        recordAt(t0.plusSeconds(5), DEVICE_A, "allow.example", "ACL", "allowed", nullRule(), null);
        assertTrue(recorder.flush());

        FirewallDecisionsResponse all = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A));
        assertEquals(5, all.summary.attempts);
        assertEquals(3, all.summary.allowed);
        assertEquals(2, all.summary.blocked);
        assertEquals(3, all.summary.targets);
        assertEquals(1, all.summary.partialTargets);
        assertEquals(1, all.summary.stageMixTargets);
        assertFalse(all.summary.scanTruncated);
        assertEquals("measured", all.coverage.sources.get(0).getStatus());
        assertTrue(all.coverage.recordingEnabled);
        assertEquals(DEVICE_A, all.context.deviceId);
        assertEquals("Europe/Berlin", all.context.timezone);
        assertEquals(NOW.minusSeconds(RETENTION), all.context.retentionStart);

        Map<String, FirewallDecisionsResponse.Item> byTarget = all.items.stream()
                .collect(Collectors.toMap(i -> i.target + "|" + i.layer + "|" + i.decision, i -> i));
        FirewallDecisionsResponse.Item mixBlocked = byTarget.get("mix.example|DNS|blocked");
        assertEquals("partiallyBlocked", mixBlocked.targetClass);
        assertEquals(List.of("mixedTime"), mixBlocked.partialReasons);
        assertFalse(mixBlocked.stageMix);
        FirewallDecisionsResponse.Item stageAllowed = byTarget.get("stage.example|ACL|allowed");
        assertEquals("blocked", stageAllowed.targetClass);
        assertTrue(stageAllowed.partialReasons.isEmpty());
        assertTrue(stageAllowed.stageMix);
        FirewallDecisionsResponse.Item stageBlocked = byTarget.get("stage.example|PATTERN|blocked");
        assertEquals("blocked", stageBlocked.targetClass);
        assertTrue(stageBlocked.stageMix);
        assertEquals("active", stageBlocked.ruleState);

        // view=partial returns only events of target mix.example
        FirewallDecisionsResponse partial = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A,
                "view", "partial"));
        assertEquals(2, partial.items.size());
        assertTrue(partial.items.stream().allMatch(i -> "mix.example".equals(i.target)));
        assertEquals(5, partial.summary.attempts); // summary stays window-scoped
        FirewallDecisionsResponse blocked = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A,
                "view", "blocked"));
        assertEquals(2, blocked.items.size());
        assertTrue(blocked.items.stream().allMatch(i -> "stage.example".equals(i.target)));
        FirewallDecisionsResponse allowed = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A,
                "view", "allowed"));
        assertEquals(1, allowed.items.size());
        assertEquals("allow.example", allowed.items.get(0).target);

        FirewallDecisionsResponse filtered = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A,
                "target", "STAGE.Example", "layer", "pattern", "decision", "blocked"));
        assertEquals(1, filtered.items.size());
        assertEquals("stage.example", filtered.items.get(0).target);
        assertEquals("PATTERN", filtered.items.get(0).layer);
    }

    @Test
    void mixedDevicesOnlyClassifiesPartialInAllDevicesView() {
        Instant t0 = NOW.minus(Duration.ofMinutes(10));
        recordAt(t0, DEVICE_A, "cross.example", "DNS", "blocked", listRule(7), null);
        recordAt(t0, DEVICE_B, "cross.example", "DNS", "allowed", nullRule(), null);
        assertTrue(recorder.flush());

        FirewallDecisionsResponse all = service.query(Map.of("preset", "1h"));
        assertEquals(1, all.summary.partialTargets);
        assertEquals("partiallyBlocked", all.items.get(0).targetClass);
        assertEquals(List.of("mixedDevices"), all.items.get(0).partialReasons);
        assertFalse(all.items.get(0).stageMix);
        // All-device merge order for equal ts: device id ascending.
        assertEquals(List.of(DEVICE_A, DEVICE_B),
                all.items.stream().map(i -> i.device.id).collect(Collectors.toList()));
        FirewallDecisionsResponse partial = service.query(Map.of("preset", "1h", "view", "partial"));
        assertEquals(2, partial.items.size());

        FirewallDecisionsResponse singleA = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A));
        assertEquals(1, singleA.items.size());
        assertEquals("blocked", singleA.items.get(0).targetClass);
        assertTrue(singleA.items.get(0).partialReasons.isEmpty());
        FirewallDecisionsResponse singleB = service.query(Map.of("preset", "1h", "deviceId", DEVICE_B));
        assertEquals("allowed", singleB.items.get(0).targetClass);
        assertFalse(singleB.items.get(0).partialReasons.contains("mixedDevices"));
    }

    @Test
    void mergeOrderAcrossDevicesSortsByTimeDescendingThenDeviceThenSequenceDescending() {
        Instant t0 = NOW.minus(Duration.ofMinutes(20));
        recordAt(t0, DEVICE_B, "b1.example", "DNS", "blocked");
        recordAt(t0.plusSeconds(5), DEVICE_A, "a1.example", "DNS", "blocked");
        recordAt(t0, DEVICE_A, "a2.example", "DNS", "allowed");
        recordAt(t0, DEVICE_A, "a3.example", "DNS", "blocked");
        assertTrue(recorder.flush());
        FirewallDecisionsResponse response = service.query(Map.of("preset", "1h"));
        assertEquals(List.of("a1.example", "a3.example", "a2.example", "b1.example"),
                response.items.stream().map(i -> i.target).collect(Collectors.toList()));
    }

    @Test
    void clampsWindowToRetentionAndDecisionStartAndReturnsHonestCoverage() {
        Instant t0 = NOW.minus(Duration.ofHours(2));
        recordAt(t0, DEVICE_A, "old.example", "DNS", "blocked");
        assertTrue(recorder.flush());

        FirewallDecisionsResponse sevenDays = service.query(Map.of("preset", "7d", "deviceId", DEVICE_A));
        assertEquals(t0, sevenDays.context.from);
        assertEquals(NOW.minusSeconds(RETENTION), sevenDays.context.retentionStart);
        assertEquals(NOW, sevenDays.context.to);
        assertEquals(t0, sevenDays.coverage.decisionStart);
        assertEquals("partial", sevenDays.coverage.sources.get(0).getStatus());
        assertEquals("retention_truncated", sevenDays.coverage.sources.get(0).getReason());
        assertEquals(1, sevenDays.items.size());

        FirewallDecisionsResponse fullyOld = service.query(Map.of(
                "from", NOW.minus(Duration.ofHours(48)).toString(),
                "to", NOW.minus(Duration.ofHours(25)).toString(),
                "deviceId", DEVICE_A));
        assertTrue(fullyOld.items.isEmpty());
        assertEquals("missing", fullyOld.coverage.sources.get(0).getStatus());
        assertEquals("retention_truncated", fullyOld.coverage.sources.get(0).getReason());

        FirewallDecisionsResponse clampedToStart = service.query(Map.of(
                "from", NOW.minus(Duration.ofHours(5)).toString(),
                "to", NOW.toString(),
                "deviceId", DEVICE_A));
        assertEquals(t0, clampedToStart.context.from);
        assertEquals(1, clampedToStart.items.size());
    }

    @Test
    void paginationCursorIsStableAcrossNewInsertsAndValidatesInputs() {
        Instant t0 = NOW.minus(Duration.ofMinutes(30));
        for (int i = 0; i < 5; i++) {
            recordAt(t0.plusSeconds(i), DEVICE_A, "p" + i + ".example", "DNS",
                    i % 2 == 0 ? "blocked" : "allowed");
        }
        assertTrue(recorder.flush());

        FirewallDecisionsResponse page1 = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A, "limit", "2"));
        assertEquals(2, page1.items.size());
        assertTrue(page1.page.hasMore);
        assertNotNull(page1.page.nextCursor);
        assertEquals(5, page1.page.scanned);

        // Insert a newer event; cursor pagination stays stable for older pages.
        recordAt(NOW.minus(Duration.ofMinutes(1)), DEVICE_A, "new.example", "DNS", "blocked");
        assertTrue(recorder.flush());
        FirewallDecisionsResponse page2 = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A,
                "limit", "2", "cursor", page1.page.nextCursor));
        assertEquals(2, page2.items.size());
        assertNull(page2.items.stream().filter(i -> "new.example".equals(i.target)).findAny().orElse(null));
        assertTrue(page2.page.hasMore);
        FirewallDecisionsResponse page3 = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A,
                "limit", "2", "cursor", page2.page.nextCursor));
        assertEquals(1, page3.items.size());
        assertFalse(page3.page.hasMore);
        assertNull(page3.page.nextCursor);
        List<String> seen = new ArrayList<>();
        page1.items.forEach(i -> seen.add(i.id));
        page2.items.forEach(i -> seen.add(i.id));
        page3.items.forEach(i -> seen.add(i.id));
        assertEquals(5, seen.size());
        assertEquals(5, seen.stream().distinct().count());

        assertThrows(BadRequestException.class, () -> service.query(Map.of("preset", "1h", "limit", "0")));
        assertThrows(BadRequestException.class, () -> service.query(Map.of("preset", "1h", "limit", "201")));
        assertThrows(BadRequestException.class, () -> service.query(Map.of("preset", "1h", "limit", "abc")));
        assertThrows(BadRequestException.class, () -> service.query(Map.of("preset", "1h", "cursor", "not-a-cursor")));
        assertThrows(BadRequestException.class, () -> service.query(Map.of("preset", "1h", "view", "bogus")));
        assertThrows(BadRequestException.class, () -> service.query(Map.of("preset", "1h", "layer", "bogus")));
        assertThrows(BadRequestException.class, () -> service.query(Map.of("preset", "1h", "decision", "failed")));
        assertThrows(BadRequestException.class, () -> service.query(Map.of("preset", "1h", "target", "a.example/path")));
        assertThrows(BadRequestException.class, () -> service.query(Map.of("preset", "1h", "extra", "1")));
    }

    @Test
    void scanTruncatedAndDroppedEventsAreVisibleInSummaryAndSource() {
        Instant t0 = NOW.minus(Duration.ofMinutes(30));
        for (int i = 0; i < 5; i++) {
            recordAt(t0.plusSeconds(i), DEVICE_A, "s" + i + ".example", "DNS", "blocked");
        }
        assertTrue(recorder.flush());
        DecisionQueryService bounded = new DecisionQueryService(clock, analysisWindow, deviceService,
                recorder, resolver, blockerService, RETENTION, 3);
        FirewallDecisionsResponse truncated = bounded.query(Map.of("preset", "1h", "deviceId", DEVICE_A));
        assertEquals(3, truncated.summary.attempts);
        assertTrue(truncated.summary.scanTruncated);
        assertEquals(3, truncated.page.scanned);
        assertEquals("partial", truncated.coverage.sources.get(0).getStatus());
        assertEquals("scan_truncated", truncated.coverage.sources.get(0).getReason());

        // Small storage cap reports dropped events and truncated coverage.
        ExecutorService smallExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "decision-query-small-test");
            t.setDaemon(true);
            return t;
        });
        FilterDecisionRecorder small = new FilterDecisionRecorder(store, mapper, clock, smallExecutor,
                2, 2097152L, 256, 200, RETENTION);
        try {
            for (int i = 0; i < 5; i++) {
                clock.setInstant(t0.plusSeconds(10 + i));
                small.recordDecision(DEVICE_B, "d" + i + ".example", "DNS", "blocked", nullRule(), null, "test");
            }
            assertTrue(small.flush());
            clock.setInstant(NOW);
            DecisionQueryService droppedService = new DecisionQueryService(clock, analysisWindow, deviceService,
                    small, resolver, blockerService, RETENTION, DecisionQueryService.DEFAULT_SCAN_BUDGET);
            FirewallDecisionsResponse response = droppedService.query(Map.of("preset", "1h", "deviceId", DEVICE_B));
            assertEquals(2, response.summary.attempts);
            assertEquals(3, response.coverage.dropped);
            assertTrue(response.coverage.truncated);
            assertEquals("partial", response.coverage.sources.get(0).getStatus());
            assertEquals("dropped_events", response.coverage.sources.get(0).getReason());
        } finally {
            small.shutdown();
            smallExecutor.shutdownNow();
            try {
                smallExecutor.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Test
    void recordingDisabledAndNoDataStatesAreHonest() {
        Instant t0 = NOW.minus(Duration.ofMinutes(10));
        FirewallDecisionsResponse noData = service.queryForDevice(DEVICE_C, Map.of("preset", "1h"));
        assertTrue(noData.items.isEmpty());
        assertEquals(Boolean.FALSE, noData.coverage.recordingEnabled);
        assertEquals("missing", noData.coverage.sources.get(0).getStatus());
        assertEquals("recording_disabled", noData.coverage.sources.get(0).getReason());

        // Events from before the toggle-off remain visible and are labelled.
        recordAt(t0, DEVICE_C, "before-off.example", "DNS", "blocked");
        assertTrue(recorder.flush());
        devices.get(DEVICE_C).setDomainRecordingEnabled(false);
        FirewallDecisionsResponse existing = service.queryForDevice(DEVICE_C, Map.of("preset", "1h"));
        assertEquals(1, existing.items.size());
        assertEquals(Boolean.FALSE, existing.coverage.recordingEnabled);
        assertEquals("partial", existing.coverage.sources.get(0).getStatus());
        assertEquals("recording_disabled", existing.coverage.sources.get(0).getReason());

        FirewallDecisionsResponse noCoverageWindow = service.queryForDevice(DEVICE_A, Map.of(
                "preset", "1h"));
        assertTrue(noCoverageWindow.items.isEmpty());
        assertEquals("missing", noCoverageWindow.coverage.sources.get(0).getStatus());
        assertEquals("no_data", noCoverageWindow.coverage.sources.get(0).getReason());
    }

    @Test
    void beforeCoverageWindowReturnsNoFakeZeros() {
        clock.setInstant(NOW);
        ExecutorService freshExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "decision-query-fresh-test");
            t.setDaemon(true);
            return t;
        });
        FilterDecisionRecorder fresh = new FilterDecisionRecorder(store, mapper, clock, freshExecutor,
                5000, 2097152L, 256, 200, RETENTION);
        try {
            DecisionQueryService freshService = new DecisionQueryService(clock, analysisWindow, deviceService,
                    fresh, resolver, blockerService, RETENTION, DecisionQueryService.DEFAULT_SCAN_BUDGET);
            FirewallDecisionsResponse response = freshService.queryForDevice(DEVICE_A, Map.of(
                    "from", NOW.minus(Duration.ofMinutes(30)).toString(),
                    "to", NOW.minus(Duration.ofMinutes(10)).toString()));
            assertTrue(response.items.isEmpty());
            assertEquals(0, response.summary.attempts);
            assertEquals(NOW, response.coverage.decisionStart);
            assertEquals("missing", response.coverage.sources.get(0).getStatus());
            assertEquals("no_data", response.coverage.sources.get(0).getReason());
        } finally {
            fresh.shutdown();
            freshExecutor.shutdownNow();
            try {
                freshExecutor.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Test
    void ruleResolutionStatesAndJumpDescriptors() {
        Instant t0 = NOW.minus(Duration.ofMinutes(20));
        recordAt(t0.plusSeconds(1), DEVICE_A, "list.example", "DNS", "blocked", listRule(7), null);
        recordAt(t0.plusSeconds(2), DEVICE_A, "indexed.example", "PATTERN", "blocked",
                new DeviceEventRule("pattern", "||indexed.example^", 9, "Indexed list", 3), null);
        recordAt(t0.plusSeconds(3), DEVICE_A, "removed.example", "PATTERN", "blocked",
                new DeviceEventRule("pattern", "||removed.example^", 11, "Stored fallback", 3), null);
        recordAt(t0.plusSeconds(4), DEVICE_A, "central.example", "DNS", "allowed",
                new DeviceEventRule("central", "42", null, "central.example", null), "DEVICE");
        recordAt(t0.plusSeconds(5), DEVICE_A, "exception.example", "DNS", "allowed",
                new DeviceEventRule("exception", "exc-1", null, null, null), null);
        recordAt(t0.plusSeconds(6), DEVICE_A, "failed.example", "DNS", "blocked",
                new DeviceEventRule("central", "failed.example", null, null, null), null);
        recordAt(t0.plusSeconds(7), DEVICE_A, "none.example", "ACL", "allowed", nullRule(), null);
        assertTrue(recorder.flush());

        when(resolver.resolve(any(), org.mockito.ArgumentMatchers.nullable(String.class))).thenAnswer(inv -> {
            DeviceEventRule rule = inv.getArgument(0);
            if (rule == null) {
                return null;
            }
            String id = rule.getRuleId();
            String type = rule.getType();
            if ("list".equals(type)) {
                return new RuleReferenceResolver.RuleResolution("list", null, 7, 2, "Resolved list",
                        "domainBlacklistService", true, true, true, null, "not_verifiable", false, null);
            }
            if ("pattern".equals(type) && Integer.valueOf(9).equals(rule.getListId())) {
                return new RuleReferenceResolver.RuleResolution("pattern", id, 9, 3, "Indexed list",
                        "filterManager", true, true, true, null, "not_verifiable_indexed", false, null);
            }
            if ("pattern".equals(type) && Integer.valueOf(11).equals(rule.getListId())) {
                return new RuleReferenceResolver.RuleResolution("pattern", id, 11, 3, null,
                        "filterManager", false, false, false, null, "not_available", true, "list");
            }
            if ("central".equals(type) && "42".equals(id)) {
                return new RuleReferenceResolver.RuleResolution("central", id, null, null, "central.example",
                        "centralDomainRuleService", null, null, null, true, "verified_present", false, null);
            }
            if ("exception".equals(type)) {
                return new RuleReferenceResolver.RuleResolution("exception", id, null, null, null,
                        "temporaryExceptionService", null, null, null, true, "verified_present", false, null);
            }
            if ("central".equals(type)) {
                throw new RuntimeException("lookup exploded");
            }
            return new RuleReferenceResolver.RuleResolution("none", null, null, null, null, null,
                    null, null, null, null, "no_rule", false, null);
        });

        FirewallDecisionsResponse response = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A));
        Map<String, FirewallDecisionsResponse.Item> byTarget = response.items.stream()
                .collect(Collectors.toMap(i -> i.target, i -> i));

        FirewallDecisionsResponse.Item list = byTarget.get("list.example");
        assertEquals("Resolved list", list.rule.listName);
        assertEquals("active", list.ruleState);
        assertEquals(7, list.rule.listId);
        assertEquals("filterList", list.jump.kind);
        assertEquals(blockerIdCache.getId(new TypeId(Type.DOMAIN, 7)), list.jump.listId);
        assertEquals("list.example", list.jump.highlight);

        FirewallDecisionsResponse.Item indexed = byTarget.get("indexed.example");
        assertEquals("not_verifiable_indexed", indexed.ruleState);
        assertEquals("||indexed.example^", indexed.rule.ruleDefinition);
        assertEquals(9, indexed.rule.listId);
        assertEquals("filterList", indexed.jump.kind);
        assertEquals(blockerIdCache.getId(new TypeId(Type.PATTERN, 9)), indexed.jump.listId);
        assertEquals("||indexed.example^", indexed.jump.highlight);
        assertFalse(indexed.jump.listId.equals(indexed.rule.listId));

        FirewallDecisionsResponse.Item removed = byTarget.get("removed.example");
        assertEquals("list_removed", removed.ruleState);
        assertEquals("Stored fallback", removed.rule.listName);
        assertEquals("none", removed.jump.kind);

        FirewallDecisionsResponse.Item central = byTarget.get("central.example");
        assertEquals("central", central.rule.type);
        assertEquals("42", central.rule.ruleId);
        assertEquals("central.example", central.rule.listName);
        assertEquals("central.example", central.rule.ruleDefinition);
        assertEquals("DEVICE", central.rule.scope);
        assertEquals("active", central.ruleState);
        assertEquals("centralRule", central.jump.kind);
        assertEquals(DEVICE_A, central.jump.deviceId);
        assertEquals("42", central.jump.ruleId);
        assertEquals("central.example", central.jump.highlight);

        FirewallDecisionsResponse.Item exception = byTarget.get("exception.example");
        assertEquals("active", exception.ruleState);
        assertEquals("deviceAnalysis", exception.jump.kind);
        assertEquals(DEVICE_A, exception.jump.deviceId);

        FirewallDecisionsResponse.Item failed = byTarget.get("failed.example");
        assertEquals("lookup_failed", failed.ruleState);
        assertEquals("none", failed.jump.kind);

        FirewallDecisionsResponse.Item none = byTarget.get("none.example");
        assertEquals("no_rule", none.ruleState);
        assertEquals("none", none.jump.kind);
        assertNull(none.rule.listName);
        assertNull(none.rule.ruleDefinition);
    }

    @Test
    void jumpResolvesBlockerApiIdsForBuiltinAndDefinitionBackedListsAndHidesUnknown() {
        Instant t0 = NOW.minus(Duration.ofMinutes(15));
        recordAt(t0.plusSeconds(1), DEVICE_A, "builtin-pattern.example", "PATTERN", "blocked",
                new DeviceEventRule("pattern", "||builtin-pattern.example^", 9, "Ad Blocker", 3), null);
        recordAt(t0.plusSeconds(2), DEVICE_A, "builtin-domain.example", "DNS", "blocked",
                new DeviceEventRule("list", null, 7, "Ads", 2), null);
        recordAt(t0.plusSeconds(3), DEVICE_A, "custom-domain.example", "DNS", "blocked",
                new DeviceEventRule("list", null, 1149, "Custom domain list", 2), null);
        recordAt(t0.plusSeconds(4), DEVICE_A, "custom-pattern.example", "PATTERN", "blocked",
                new DeviceEventRule("pattern", "||custom-pattern.example^", 200, "Custom pattern list", 3), null);
        recordAt(t0.plusSeconds(5), DEVICE_A, "unknown-blocker.example", "DNS", "blocked",
                new DeviceEventRule("list", null, 88, "Hidden internal list", 2), null);
        assertTrue(recorder.flush());

        FirewallDecisionsResponse response = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A));
        Map<String, FirewallDecisionsResponse.Item> byTarget = response.items.stream()
                .collect(Collectors.toMap(i -> i.target, i -> i));

        FirewallDecisionsResponse.Item builtinPattern = byTarget.get("builtin-pattern.example");
        assertEquals(9, builtinPattern.rule.listId);
        assertEquals("filterList", builtinPattern.jump.kind);
        assertEquals(blockerIdCache.getId(new TypeId(Type.PATTERN, 9)), builtinPattern.jump.listId);
        assertEquals("||builtin-pattern.example^", builtinPattern.jump.ruleId);

        FirewallDecisionsResponse.Item builtinDomain = byTarget.get("builtin-domain.example");
        assertEquals(7, builtinDomain.rule.listId);
        assertEquals("filterList", builtinDomain.jump.kind);
        assertEquals(blockerIdCache.getId(new TypeId(Type.DOMAIN, 7)), builtinDomain.jump.listId);
        assertFalse(builtinDomain.jump.listId.equals(builtinDomain.rule.listId));

        FirewallDecisionsResponse.Item customDomain = byTarget.get("custom-domain.example");
        assertEquals(1149, customDomain.rule.listId);
        assertEquals("filterList", customDomain.jump.kind);
        assertEquals(3, customDomain.jump.listId);

        FirewallDecisionsResponse.Item customPattern = byTarget.get("custom-pattern.example");
        assertEquals(200, customPattern.rule.listId);
        assertEquals("filterList", customPattern.jump.kind);
        assertEquals(1002, customPattern.jump.listId);

        FirewallDecisionsResponse.Item unknown = byTarget.get("unknown-blocker.example");
        assertEquals("active", unknown.ruleState);
        assertEquals(88, unknown.rule.listId);
        assertEquals("none", unknown.jump.kind);
        assertNull(unknown.jump.listId);

        // Process-local pseudo ids stay stable across repeated reads.
        assertEquals(builtinPattern.jump.listId,
                service.query(Map.of("preset", "1h", "deviceId", DEVICE_A)).items.stream()
                        .filter(i -> "builtin-pattern.example".equals(i.target))
                        .findFirst().orElseThrow().jump.listId);
    }

    @Test
    void exactTargetFilterMatchesNormalizedLeadingDotListTarget() {
        Instant t0 = NOW.minus(Duration.ofMinutes(5));
        recordAt(t0, DEVICE_A, ".list-alpha.example", "DNS", "blocked", listRule(7), null);
        assertTrue(recorder.flush());

        FirewallDecisionsResponse normalized = service.query(Map.of(
                "preset", "1h", "deviceId", DEVICE_A, "target", "list-alpha.example"));
        assertEquals(1, normalized.items.size());
        assertEquals("list-alpha.example", normalized.items.get(0).target);
        assertEquals("filterList", normalized.items.get(0).jump.kind);

        FirewallDecisionsResponse dottedQuery = service.query(Map.of(
                "preset", "1h", "deviceId", DEVICE_A, "target", ".List-Alpha.Example."));
        assertEquals(1, dottedQuery.items.size());
        assertEquals("list-alpha.example", dottedQuery.items.get(0).target);
    }

    @Test
    void deviceNameFallsBackToDeviceIdWhenNameIsMissing() {
        devices.get(DEVICE_B).setName(null);
        Instant t0 = NOW.minus(Duration.ofMinutes(5));
        recordAt(t0, DEVICE_B, "noname.example", "DNS", "blocked");
        assertTrue(recorder.flush());
        FirewallDecisionsResponse response = service.queryForDevice(DEVICE_B, Map.of("preset", "1h"));
        assertEquals(1, response.items.size());
        assertEquals(DEVICE_B, response.items.get(0).device.id);
        assertEquals(DEVICE_B, response.items.get(0).device.name);
    }

    @Test
    void connectionEventsAreExcludedFromSummaryAndReturnedOnlyAsTargetOrLayerContextRows() {
        Instant t0 = NOW.minus(Duration.ofMinutes(10));
        recordAt(t0.plusSeconds(1), DEVICE_A, "site.example", "DNS", "allowed");
        recordAt(t0.plusSeconds(2), DEVICE_A, "site.example", "PATTERN", "blocked");
        recordConnectionAt(t0.plusSeconds(3), DEVICE_A, "site.example", "QUIC", "allowed", "sink-quic");
        recordConnectionAt(t0.plusSeconds(4), DEVICE_A, "site.example", "QUIC", "blocked", "sink-quic");
        recordConnectionAt(t0.plusSeconds(5), DEVICE_A, "only-conn.example", "TLS", "allowed", "sink-tls");
        recordConnectionAt(t0.plusSeconds(6), DEVICE_A, "other.example", "QUIC", "allowed", "sink-quic");
        recordConnectionAt(t0.plusSeconds(7), DEVICE_B, "conn-only-device.example", "TLS", "blocked", "sink-tls");
        assertTrue(recorder.flush());

        FirewallDecisionsResponse all = service.query(Map.of("preset", "1h", "deviceId", DEVICE_A));
        assertEquals(2, all.summary.attempts);
        assertEquals(1, all.summary.allowed);
        assertEquals(1, all.summary.blocked);
        assertEquals(1, all.summary.targets);
        assertEquals(0, all.summary.partialTargets);
        assertEquals(1, all.summary.stageMixTargets);
        assertEquals(2, all.items.size());
        assertTrue(all.items.stream().allMatch(i -> i.kind == null));
        Map<String, FirewallDecisionsResponse.LayerCoverage> layers = all.coverage.layers.stream()
                .collect(Collectors.toMap(l -> l.layer, l -> l));
        assertEquals("measured", layers.get("TLS").status);
        assertEquals(1, layers.get("TLS").events);
        assertEquals("measured", layers.get("QUIC").status);
        assertEquals(3, layers.get("QUIC").events);

        // Exact target filter exposes connection rows as context with the
        // target's non-connection classification.
        FirewallDecisionsResponse byTarget = service.query(Map.of("preset", "1h",
                "deviceId", DEVICE_A, "target", "site.example"));
        assertEquals(4, byTarget.items.size());
        assertEquals(2, byTarget.items.stream().filter(i -> "connection".equals(i.kind)).count());
        for (FirewallDecisionsResponse.Item item : byTarget.items) {
            assertEquals("blocked", item.targetClass);
            assertTrue(item.stageMix);
            if ("connection".equals(item.kind)) {
                assertEquals("none", item.rule.type);
                assertEquals("no_rule", item.ruleState);
                assertEquals("none", item.jump.kind);
                assertTrue(item.partialReasons.isEmpty());
                assertNull(item.rule.ruleId);
            }
        }
        // Layer filter returns only matching connection context rows when no
        // decision rows exist in that layer.
        FirewallDecisionsResponse quic = service.query(Map.of("preset", "1h",
                "deviceId", DEVICE_A, "layer", "QUIC"));
        assertEquals(3, quic.items.size());
        assertTrue(quic.items.stream().allMatch(i -> "connection".equals(i.kind) && "QUIC".equals(i.layer)));
        FirewallDecisionsResponse quicBlocked = service.query(Map.of("preset", "1h",
                "deviceId", DEVICE_A, "layer", "QUIC", "decision", "blocked"));
        assertEquals(1, quicBlocked.items.size());
        assertEquals("site.example", quicBlocked.items.get(0).target);
        FirewallDecisionsResponse tls = service.query(Map.of("preset", "1h",
                "deviceId", DEVICE_A, "layer", "TLS"));
        assertEquals(1, tls.items.size());
        assertEquals("only-conn.example", tls.items.get(0).target);
        assertEquals("connection", tls.items.get(0).kind);

        // Connection-only target has no target classification; view=all
        // returns the context row, a classification view does not.
        FirewallDecisionsResponse onlyConn = service.query(Map.of("preset", "1h",
                "deviceId", DEVICE_A, "target", "only-conn.example"));
        assertEquals(1, onlyConn.items.size());
        assertNull(onlyConn.items.get(0).targetClass);
        assertTrue(onlyConn.items.get(0).partialReasons.isEmpty());
        assertFalse(onlyConn.items.get(0).stageMix);
        assertTrue(service.query(Map.of("preset", "1h", "deviceId", DEVICE_A,
                "target", "only-conn.example", "view", "blocked")).items.isEmpty());
        assertEquals(1, service.query(Map.of("preset", "1h", "deviceId", DEVICE_A,
                "target", "only-conn.example", "view", "all")).items.size());

        // Device with only connection events: summary stays 0/0 and default
        // listing has no rows, but a layer query exposes the single context row.
        FirewallDecisionsResponse connOnlyDevice = service.queryForDevice(DEVICE_B, Map.of("preset", "1h"));
        assertEquals(0, connOnlyDevice.summary.attempts);
        assertEquals(0, connOnlyDevice.summary.allowed);
        assertEquals(0, connOnlyDevice.summary.blocked);
        assertEquals(0, connOnlyDevice.summary.targets);
        assertTrue(connOnlyDevice.items.isEmpty());
        FirewallDecisionsResponse connOnlyLayer = service.queryForDevice(DEVICE_B,
                Map.of("preset", "1h", "layer", "TLS"));
        assertEquals(1, connOnlyLayer.items.size());
        assertEquals("connection", connOnlyLayer.items.get(0).kind);
        assertEquals("blocked", connOnlyLayer.items.get(0).decision);
    }

    @Test
    void layerCoverageTlsAndQuicIsHonestAboutSinkInstrumentationAndEvents() {
        DeviceEventInstrumentationRegistry registry = new DeviceEventInstrumentationRegistry(clock);
        service.setInstrumentationRegistry(registry);
        FirewallDecisionsResponse none = service.queryForDevice(DEVICE_A, Map.of("preset", "1h"));
        Map<String, FirewallDecisionsResponse.LayerCoverage> noneLayers = none.coverage.layers.stream()
                .collect(Collectors.toMap(l -> l.layer, l -> l));
        assertEquals("missing", noneLayers.get("TLS").status);
        assertEquals("not_instrumented", noneLayers.get("TLS").reason);
        assertEquals("missing", noneLayers.get("QUIC").status);
        assertEquals("not_instrumented", noneLayers.get("QUIC").reason);

        registry.recordHeartbeat("tls-forwarder", clock.millis());
        FirewallDecisionsResponse tlsRegistered = service.queryForDevice(DEVICE_A, Map.of("preset", "1h"));
        Map<String, FirewallDecisionsResponse.LayerCoverage> tlsLayers = tlsRegistered.coverage.layers.stream()
                .collect(Collectors.toMap(l -> l.layer, l -> l));
        assertEquals("missing", tlsLayers.get("TLS").status);
        assertEquals("no_data", tlsLayers.get("TLS").reason);
        assertEquals("not_instrumented", tlsLayers.get("QUIC").reason);

        registry.recordHeartbeat("quic-proxy", clock.millis());
        FirewallDecisionsResponse quicRegistered = service.queryForDevice(DEVICE_A, Map.of("preset", "1h"));
        Map<String, FirewallDecisionsResponse.LayerCoverage> quicLayers = quicRegistered.coverage.layers.stream()
                .collect(Collectors.toMap(l -> l.layer, l -> l));
        assertEquals("no_data", quicLayers.get("TLS").reason);
        assertEquals("no_data", quicLayers.get("QUIC").reason);

        Instant t0 = NOW.minus(Duration.ofMinutes(2));
        recordConnectionAt(t0, DEVICE_A, "tls.example", "TLS", "allowed", "sink-tls");
        recordConnectionAt(t0.plusSeconds(1), DEVICE_A, "quic.example", "QUIC", "blocked", "sink-quic");
        assertTrue(recorder.flush());
        FirewallDecisionsResponse measured = service.queryForDevice(DEVICE_A, Map.of("preset", "1h"));
        Map<String, FirewallDecisionsResponse.LayerCoverage> measuredLayers = measured.coverage.layers.stream()
                .collect(Collectors.toMap(l -> l.layer, l -> l));
        assertEquals("measured", measuredLayers.get("TLS").status);
        assertEquals(1, measuredLayers.get("TLS").events);
        assertNull(measuredLayers.get("TLS").reason);
        assertEquals("measured", measuredLayers.get("QUIC").status);
        assertEquals(1, measuredLayers.get("QUIC").events);
        assertNull(measuredLayers.get("QUIC").reason);

        // Events themselves prove instrumentation even without a fresh heartbeat.
        DecisionQueryService noRegistryService = new DecisionQueryService(clock, analysisWindow, deviceService,
                recorder, resolver, blockerService, RETENTION, DecisionQueryService.DEFAULT_SCAN_BUDGET);
        FirewallDecisionsResponse eventsOnly = noRegistryService.queryForDevice(DEVICE_A, Map.of("preset", "1h"));
        Map<String, FirewallDecisionsResponse.LayerCoverage> eventsOnlyLayers = eventsOnly.coverage.layers.stream()
                .collect(Collectors.toMap(l -> l.layer, l -> l));
        assertEquals("measured", eventsOnlyLayers.get("TLS").status);
        assertEquals("measured", eventsOnlyLayers.get("QUIC").status);
    }

    @Test
    void layerCoverageMarksUninstrumentedTlsAndQuicAndInstrumentedLayers() {
        Instant t0 = NOW.minus(Duration.ofMinutes(5));
        recordAt(t0, DEVICE_A, "dns.example", "DNS", "allowed");
        recordAt(t0.plusSeconds(1), DEVICE_A, "acl.example", "ACL", "blocked");
        assertTrue(recorder.flush());
        FirewallDecisionsResponse response = service.queryForDevice(DEVICE_A, Map.of("preset", "1h"));
        Map<String, FirewallDecisionsResponse.LayerCoverage> layers = response.coverage.layers.stream()
                .collect(Collectors.toMap(l -> l.layer, l -> l));
        assertEquals("measured", layers.get("DNS").status);
        assertEquals(1, layers.get("DNS").events);
        assertEquals("measured", layers.get("ACL").status);
        assertEquals("missing", layers.get("PATTERN").status);
        assertEquals("no_data", layers.get("PATTERN").reason);
        assertEquals("missing", layers.get("TLS").status);
        assertEquals("not_instrumented", layers.get("TLS").reason);
        assertEquals("missing", layers.get("QUIC").status);
        assertEquals("not_instrumented", layers.get("QUIC").reason);
    }

    @Test
    void recordedPreIngestDropsAreVisibleInCoverageWithoutInventedRows() {
        Instant t0 = NOW.minus(Duration.ofMinutes(5));
        recordAt(t0, DEVICE_A, "real.example", "DNS", "allowed");
        clock.setInstant(t0.plusSeconds(1));
        recorder.recordDroppedEvents(DEVICE_A, 2);
        clock.setInstant(NOW);
        assertTrue(recorder.flush());
        FirewallDecisionsResponse response = service.queryForDevice(DEVICE_A, Map.of("preset", "1h"));
        assertEquals(1, response.items.size());
        assertEquals("real.example", response.items.get(0).target);
        assertEquals(1, response.summary.attempts);
        assertEquals(2L, response.coverage.dropped);
        assertTrue(response.coverage.truncated);
    }

    @Test
    void storeFailureReturnsSourceUnavailableInsteadOfThrowing() {
        FilterDecisionRecorder failing = mock(FilterDecisionRecorder.class);
        when(failing.getDecisionStart(any(Collection.class))).thenReturn(NOW.minus(Duration.ofMinutes(5)));
        when(failing.readDeviceEvents(any(), any(), any(), anyInt()))
                .thenReturn(new FilterDecisionRecorder.DeviceReadResult(Collections.emptyList(),
                        new FilterDecisionRecorder.DeviceCoverage(true, 0, false, null, 0), true, false, 0));
        DecisionQueryService failingService = new DecisionQueryService(clock, analysisWindow, deviceService,
                failing, resolver, blockerService, RETENTION, DecisionQueryService.DEFAULT_SCAN_BUDGET);
        FirewallDecisionsResponse response = failingService.queryForDevice(DEVICE_A, Map.of("preset", "1h"));
        assertTrue(response.items.isEmpty());
        assertEquals("missing", response.coverage.sources.get(0).getStatus());
        assertEquals("source_unavailable", response.coverage.sources.get(0).getReason());
    }

    @Test
    void deviceEndpointRejectsUnknownOrMalformedDeviceAndDeviceIdQueryParameter() {
        assertThrows(NotFoundException.class, () -> service.queryForDevice("device:ffffffffffff", Map.of("preset", "1h")));
        assertThrows(NotFoundException.class, () -> service.queryForDevice("", Map.of("preset", "1h")));
        assertThrows(BadRequestException.class, () -> service.queryForDevice("bad device id", Map.of("preset", "1h")));
        assertThrows(BadRequestException.class, () -> service.queryForDevice(DEVICE_A,
                Map.of("preset", "1h", "deviceId", DEVICE_B)));
        assertThrows(BadRequestException.class, () -> service.query(
                Map.of("preset", "1h", "deviceId", "device:ffffffffffff")));
    }

    static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void setInstant(Instant instant) {
            this.instant = instant;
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
