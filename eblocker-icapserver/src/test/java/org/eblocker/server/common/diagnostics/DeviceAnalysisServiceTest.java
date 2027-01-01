package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import io.netty.channel.embedded.EmbeddedChannel;
import org.eblocker.server.common.blacklist.BlockedDomainLog;
import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.blacklist.DomainBlockingService;
import org.eblocker.server.common.blacklist.RequestHandler;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventStage;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.common.service.DomainRecordingService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterStore;
import org.eblocker.server.icap.filter.FilterStoreConfiguration;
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
import java.util.Collections;
import java.util.List;
import java.util.Map;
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

class DeviceAnalysisServiceTest {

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
    private TemporaryExceptionService temporaryExceptionService;
    private FilterManager filterManager;
    private DomainBlacklistService domainBlacklistService;
    private DiagnosticRunService runService;
    private DeviceAnalysisService service;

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
        when(deviceService.getDeviceById(anyString())).thenAnswer(inv -> {
            String id = inv.getArgument(0);
            if (!DEVICES.contains(id)) {
                return null;
            }
            Device device = new Device();
            device.setId(id);
            device.setName("Wohnzimmer-Alexa".equals(id) ? "Wohnzimmer-Alexa" : "Device " + id);
            return device;
        });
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
            Thread t = new Thread(r, "device-analysis-service-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(store, mapper, clock, recorderExecutor, 5000, 2097152L, 500, 120L);
        temporaryExceptionService = new TemporaryExceptionService(clock);
        filterManager = mock(FilterManager.class);
        domainBlacklistService = mock(DomainBlacklistService.class);
        runService = new DiagnosticRunService(registry, store, analysisWindow, deviceService, modeService,
                new DiagnosticRunAuditLog(), auditStore, recorder, clock, TTL, 2, 30L, 20, 120L, scheduler);
        service = new DeviceAnalysisService(runService, store, recorder, temporaryExceptionService, deviceService,
                filterManager, domainBlacklistService, new DiagnosticRunAuditLog(), auditStore, clock,
                mapper, 500);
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

    private DiagnosticRun startAnalysis(String deviceId, Long durationSeconds) {
        Map<String, Object> params = durationSeconds != null ? Map.of("durationSeconds", durationSeconds) : null;
        return runService.startRun(new DiagnosticRunRequest("DEVICE_ANALYSIS", deviceId, params, null),
                DiagnosticActor.adminconsole());
    }

    private DiagnosticRun startDefaultAnalysis() {
        return startAnalysis("device-1", null);
    }

    @Test
    void descriptorIsAvailableAndCarriesStartConfirmationAndExceptionMetadata() {
        DiagnosticToolDescriptor descriptor = registry.find("DEVICE_ANALYSIS").orElseThrow();
        assertEquals(DiagnosticToolRegistry.AVAILABILITY_AVAILABLE, descriptor.getAvailability());
        assertNull(descriptor.getAvailabilityReason());
        assertTrue(descriptor.isDeviceRequired());
        assertEquals(DiagnosticToolGating.DEVELOPER_MODE, descriptor.getGating());
        assertEquals(600L, descriptor.getDefaultDurationSeconds());
        assertEquals(1800L, descriptor.getMaxDurationSeconds());
        assertEquals(List.of(300L, 600L, 900L, 1800L), descriptor.getAllowedDurationsSeconds());
        assertNotNull(descriptor.getPrivacyNoteKey());
        assertNotNull(descriptor.getNotRecordedNoteKey());
        assertNotNull(descriptor.getVisibilityNoteKey());
        assertNotNull(descriptor.getRetentionNoteKey());
        assertEquals(120L, descriptor.getPreRollSeconds());
        assertEquals(500, descriptor.getPreRollMaxEvents());
        assertFalse(descriptor.getPreRollSupported());
        assertEquals(DeviceAnalysisService.PRE_ROLL_REASON, descriptor.getPreRollReason());
        assertTrue(descriptor.getExceptionSupported());
        assertEquals(300L, descriptor.getExceptionDefaultDurationSeconds());
        assertEquals(1800L, descriptor.getExceptionMaxDurationSeconds());
        assertEquals(List.of("dns", "pattern", "https"), descriptor.getExceptionLayers());
        assertEquals(List.of("pf"), descriptor.getExceptionDeferredLayers());
    }

    @Test
    void startEnforcesAllowedDurationsDefaultAndNeverBeyondThirtyMinutes() {
        DiagnosticRun run = startDefaultAnalysis();
        assertEquals(600L, Duration.between(run.getStartedAt(), run.getEndsAt()).getSeconds());
        assertEquals(DiagnosticRunState.RUNNING, run.getState());
        assertEquals("EVENT_TIMELINE", run.getResultType());
        assertTrue(recorder.isCapturingDevice("device-1"));
        assertFalse(recorder.isCapturingDevice("device-2"));

        runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());

        for (long allowed : List.of(300L, 600L, 900L, 1800L)) {
            DiagnosticRun started = startAnalysis("device-1", allowed);
            assertEquals(allowed, Duration.between(started.getStartedAt(), started.getEndsAt()).getSeconds());
            runService.cancelRun(started.getId(), DiagnosticActor.adminconsole());
        }
        for (long invalid : List.of(1L, 120L, 3600L, 86400L)) {
            assertThrows(BadRequestException.class, () -> startAnalysis("device-1", invalid));
        }
    }

    @Test
    void oneAnalysisPerDeviceAndMaxConcurrentConflicts() {
        DiagnosticRun first = startAnalysis("device-1", null);
        assertThrows(DiagnosticRunConflictException.class, () -> startAnalysis("device-1", 300L));
        DiagnosticRun second = startAnalysis("device-2", null);
        try {
            startAnalysis("device-1", null);
        } catch (DiagnosticRunConflictException e) {
            assertEquals("device", e.getReason());
        }
        try {
            DiagnosticRun conflict = runService.startRun(new DiagnosticRunRequest("SYSTEM_INFO", null, null, null),
                    DiagnosticActor.adminconsole());
            assertNull(conflict);
        } catch (DiagnosticRunConflictException e) {
            assertEquals("maxConcurrent", e.getReason());
        }
        runService.endRun(first.getId(), DiagnosticActor.adminconsole());
        runService.endRun(second.getId(), DiagnosticActor.adminconsole());
    }

    @Test
    void realEventsFlowThroughHooksForThatDeviceOnlyAndIncludeExceptions() throws Exception {
        DiagnosticRun run = startDefaultAnalysis();
        DeviceEventRecorder real = recorder;
        // hook-like metadata calls through the real recorder for the captured device
        real.recordDnsQuery("device-1", "music.amazon.de", "A", "request-handler");
        real.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "||music.amazon.de^", 7, "Ads", 3, null, "pattern");
        real.recordAbort("device-1", "music.amazon.de", "blocked", "pattern");
        real.recordDnsQuery("device-2", "other.example", "A", "request-handler");
        real.recordDnsQuery("device-1", "https://SECRET_PATH?token=SECRET/", "A", "request-handler");

        DiagnosticEventsResponse events = runService.listEvents(run.getId(),
                new DiagnosticEventQuery(0L, null, null, 100));
        assertEquals(4, events.getEvents().size());
        assertTrue(events.getEvents().stream().allMatch(e -> "device-1".equals(e.getDeviceId())));
        assertTrue(events.getEvents().stream().noneMatch(e -> e.getDomain() != null
                && (e.getDomain().contains("SECRET") || e.getDomain().contains("?"))));

        DeviceAnalysisExceptionResponse created = service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("music.amazon.de", 2L, 300L), DiagnosticActor.adminconsole());
        assertEquals(DeviceAnalysisExceptionStatus.ACTIVE, created.getException().getStatus());
        assertEquals(5, runService.listEvents(run.getId(),
                new DiagnosticEventQuery(0L, null, null, 100)).getEvents().size());
        assertTrue(runService.listEvents(run.getId(), new DiagnosticEventQuery(0L, DeviceEventStage.EXCEPTION, null, 100))
                .getEvents().stream().anyMatch(e -> "exception_created".equals(e.getDecision())
                        && "music.amazon.de".equals(e.getDomain())));
        assertTrue(service.getSummary(run.getId()).getCountsByStage().get("EXCEPTION") >= 1);
    }

    @Test
    void timelineGroupsByDeviceDomainProximityAndResolvesRulesReadTimeIncludingRemovedList() {
        FilterStoreConfiguration configuration = mock(FilterStoreConfiguration.class);
        when(configuration.getName()).thenReturn("Ads");
        when(configuration.isEnabled()).thenReturn(true);
        when(configuration.getCategory()).thenReturn(org.eblocker.server.icap.filter.Category.EBLOCKER);
        when(filterManager.getFilterStoreConfigurationById(7)).thenReturn(configuration);
        FilterStore filterStore = mock(FilterStore.class);
        when(filterStore.get("||music.amazon.de^")).thenReturn(mock(Filter.class));
        when(filterStore.getFilters()).thenReturn(Collections.singletonList(mock(Filter.class)));
        when(filterManager.getFilterStore(7)).thenReturn(filterStore);
        when(filterManager.getFilterStoreConfigurationById(8)).thenReturn(null);

        DiagnosticRun run = startDefaultAnalysis();
        clock.advanceSeconds(5);
        recorder.recordDnsQuery("device-1", "music.amazon.de", "A", "request-handler");
        clock.advanceSeconds(1);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "||music.amazon.de^", 7, "stored-old-name", 3, null, "pattern");
        clock.advanceSeconds(1);
        recorder.recordAbort("device-1", "music.amazon.de", "blocked", "pattern");
        clock.advanceSeconds(5);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "||gone.example^", 8, "RemovedList", 3, null, "pattern");
        clock.advanceSeconds(1);
        recorder.recordDnsQuery("device-1", "other.example", "A", "request-handler");
        recorder.recordDnsQuery("device-2-unused", "ignored.example", "A", "request-handler");

        DeviceAnalysisTimelineResponse timeline = service.getTimeline(run.getId(), 2000L);
        assertEquals(3, timeline.getGroups().size());
        @SuppressWarnings("unchecked")
        Map<String, Object> first = (Map<String, Object>) timeline.getTimeline().get(0);
        assertEquals("operation", first.get("kind"));
        assertEquals("music.amazon.de", first.get("domain"));
        assertEquals("device-1", first.get("deviceId"));
        assertEquals(3, ((Number) first.get("eventCount")).intValue());
        assertEquals(1L, ((Number) first.get("startSeq")).longValue());
        assertEquals(3L, ((Number) first.get("endSeq")).longValue());
        @SuppressWarnings("unchecked")
        List<DeviceAnalysisEventView> firstEvents = (List<DeviceAnalysisEventView>) first.get("events");
        assertEquals(3, firstEvents.size());
        Map<String, Object> resolved = firstEvents.get(1).getRuleResolution();
        assertEquals("Ads", resolved.get("listName"));
        assertEquals(true, resolved.get("listExists"));
        assertEquals(true, resolved.get("ruleExists"));
        assertEquals(false, resolved.get("removed"));
        assertEquals("filterManager", resolved.get("listNameSource"));

        @SuppressWarnings("unchecked")
        Map<String, Object> second = (Map<String, Object>) timeline.getTimeline().get(1);
        @SuppressWarnings("unchecked")
        List<DeviceAnalysisEventView> secondEvents = (List<DeviceAnalysisEventView>) second.get("events");
        Map<String, Object> removed = secondEvents.get(0).getRuleResolution();
        assertEquals(false, removed.get("listExists"));
        assertEquals(true, removed.get("removed"));
        assertEquals(DeviceAnalysisService.KEY_LIST_REMOVED, removed.get("removedLabelKey"));
        assertNull(removed.get("listName"));

        assertTrue(timeline.getMarkers().isEmpty());
        assertFalse(timeline.getSummary().isNoMeasurement());
    }

    @Test
    void summaryReportsCountsSourcesDroppedFirstProblemsAndNoMeasurement() {
        DiagnosticRun emptyRun = startDefaultAnalysis();
        DeviceAnalysisSummary empty = service.getSummary(emptyRun.getId());
        assertTrue(empty.isNoMeasurement());
        assertEquals(DeviceAnalysisService.KEY_NO_MEASUREMENT, empty.getNoMeasurementKey());
        assertEquals(0, empty.getEventCount());
        assertEquals("missing", sourceOf(empty, DeviceEventStage.QUIC).getStatus());
        assertEquals("not_instrumented", sourceOf(empty, DeviceEventStage.QUIC).getReason());
        assertEquals("missing", sourceOf(empty, DeviceEventStage.TOR).getStatus());
        assertEquals("device_not_routed", sourceOf(empty, DeviceEventStage.TOR).getReason());
        assertEquals("not_instrumented", sourceOf(empty, DeviceEventStage.TLS_HANDSHAKE).getReason());
        assertEquals("not_instrumented", sourceOf(empty, DeviceEventStage.DNS_CNAME).getReason());
        assertEquals("no_data", sourceOf(empty, DeviceEventStage.DNS_QUERY).getReason());
        assertFalse(empty.isPreRollSupported());
        assertEquals(DeviceAnalysisService.PRE_ROLL_REASON, empty.getPreRollReason());
        assertEquals(120L, empty.getPreRollSeconds());
        assertEquals(500, empty.getPreRollMaxEvents());
        runService.endRun(emptyRun.getId(), DiagnosticActor.adminconsole());

        DiagnosticRun run = startAnalysis("device-2", null);
        clock.advanceSeconds(2);
        runService.addMarker(run.getId(), new DiagnosticMarkerRequest(null, "Wiedergabestart"),
                DiagnosticActor.adminconsole());
        clock.advanceSeconds(1);
        recorder.recordFilterDecision("device-2", "blocked.example", "blocked", "pattern",
                "rule", 1, "L", 2, null, "pattern");
        clock.advanceSeconds(1);
        recorder.recordAbort("device-2", "blocked.example", "timeout", "pattern");
        DeviceAnalysisSummary summary = service.getSummary(run.getId());
        assertFalse(summary.isNoMeasurement());
        assertNull(summary.getNoMeasurementKey());
        assertEquals(Boolean.TRUE, summary.getReferenceMarker().getReference());
        assertNotNull(summary.getFirstBlockAfterMarker());
        assertEquals("blocked.example", summary.getFirstBlockAfterMarker().get("domain"));
        assertNotNull(summary.getFirstErrorAfterMarker());
        assertEquals("ABORT", summary.getFirstErrorAfterMarker().get("stage"));
        assertNotNull(summary.getFirstIssueAfterMarker());
        assertEquals(1, summary.getCountsByStage().get("FILTER_DECISION"));
        assertEquals("measured", sourceOf(summary, DeviceEventStage.FILTER_DECISION).getStatus());
        assertEquals(1, sourceOf(summary, DeviceEventStage.FILTER_DECISION).getCount());
    }

    @Test
    void requestHandlerHooksFeedRealAnalysisRunAndOtherToolsStayEventFree() {
        Device device = new Device();
        device.setId("device-1");
        device.setIpAddresses(Collections.singletonList(IpAddress.parse("10.10.10.99")));
        device.setOperatingUser(1);
        when(deviceService.getDeviceByIp(IpAddress.parse("10.10.10.99"))).thenReturn(device);
        DomainBlockingService blocking = mock(DomainBlockingService.class);
        when(blocking.isBlocked(any(Device.class), anyString())).thenAnswer(inv ->
                new DomainBlockingService.Decision(true, inv.getArgument(1), 1, 100, 1, "target.example"));
        DiagnosticRun run = startDefaultAnalysis();
        RequestHandler handler = new RequestHandler(mock(BlockedDomainLog.class), blocking, deviceService,
                mock(FilterStatisticsService.class), mock(DomainRecordingService.class), recorder);
        EmbeddedChannel channel = new EmbeddedChannel(handler);
        channel.writeInbound("10.10.10.99 http music.amazon.de/SECRET_PATH?token=SECRET -");
        channel.readOutbound();
        channel.finishAndReleaseAll();

        List<org.eblocker.server.common.recorder.DeviceEvent> events =
                recorder.listAllEvents(runService.getRun(run.getId()));
        assertTrue(events.stream().anyMatch(e -> e.getStage() == DeviceEventStage.DNS_QUERY
                && "music.amazon.de".equals(e.getDomain())));
        assertTrue(events.stream().anyMatch(e -> e.getStage() == DeviceEventStage.FILTER_DECISION
                && "blocked".equals(e.getDecision())));
        assertTrue(events.stream().anyMatch(e -> e.getStage() == DeviceEventStage.ABORT));
        assertTrue(events.stream().noneMatch(e -> e.getDomain() != null && e.getDomain().contains("SECRET")));
        runService.endRun(run.getId(), DiagnosticActor.adminconsole());

        // non-DEVICE_ANALYSIS tools never activate event capture
        DiagnosticRun other = runService.startRun(new DiagnosticRunRequest("SYSTEM_INFO", null, null, null),
                DiagnosticActor.adminconsole());
        assertFalse(recorder.isCapturingDevice("device-1"));
        assertFalse(recorder.isCapturingDevice("device-2"));
        assertTrue(recorder.listAllEvents(other).isEmpty());
        runService.endRun(other.getId(), DiagnosticActor.adminconsole());
    }

    @Test
    void timelineSummaryAndExportContainOnlyAllowlistedMetadataFields() throws Exception {
        FilterStoreConfiguration configuration = mock(FilterStoreConfiguration.class);
        when(configuration.getName()).thenReturn("Ads");
        when(configuration.isEnabled()).thenReturn(true);
        when(configuration.getCategory()).thenReturn(org.eblocker.server.icap.filter.Category.EBLOCKER);
        when(filterManager.getFilterStoreConfigurationById(7)).thenReturn(configuration);
        FilterStore filterStore = mock(FilterStore.class);
        when(filterStore.get("||music.amazon.de^")).thenReturn(mock(Filter.class));
        when(filterStore.getFilters()).thenReturn(Collections.singletonList(mock(Filter.class)));
        when(filterManager.getFilterStore(7)).thenReturn(filterStore);
        DiagnosticRun run = startDefaultAnalysis();
        clock.advanceSeconds(2);
        recorder.recordDnsQuery("device-1", "music.amazon.de", "A", "request-handler");
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "||music.amazon.de^", 7, "Ads", 3, null, "pattern");
        runService.addMarker(run.getId(), new DiagnosticMarkerRequest(null, "Start"), DiagnosticActor.adminconsole());
        service.createException(run.getId(), new DeviceAnalysisExceptionRequest("music.amazon.de", 2L, 300L),
                DiagnosticActor.adminconsole());

        Set<String> forbidden = Set.of("url", "path", "query", "headers", "header", "cookie", "cookies",
                "body", "authorization", "payload", "content", "clientIp", "clientAddress", "packet");
        assertNoForbiddenKeys(mapper.readTree(mapper.writeValueAsString(service.getTimeline(run.getId(), 2000L))), forbidden);
        assertNoForbiddenKeys(mapper.readTree(mapper.writeValueAsString(service.getSummary(run.getId()))), forbidden);
        assertNoForbiddenKeys(mapper.readTree(service.export(run.getId()).getBody()), forbidden);
        String export = new String(service.export(run.getId()).getBody(), java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(export.contains("SECRET_PATH"));
        assertTrue(export.contains("music.amazon.de"));

        runService.clearAllRuns();
        assertEquals(0, temporaryExceptionService.size());
        assertThrows(NotFoundException.class, () -> runService.getRun(run.getId()));
    }

    @Test
    void cancelAndRunExpiryEndActiveExceptions() {
        DiagnosticRun run = startAnalysis("device-1", null);
        clock.advanceSeconds(2);
        recorder.recordFilterDecision("device-1", "cancel.example", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        service.createException(run.getId(), new DeviceAnalysisExceptionRequest("cancel.example", 1L, 300L),
                DiagnosticActor.adminconsole());
        runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());
        DeviceAnalysisException cancelled = runService.getRun(run.getId()).getException();
        assertEquals(DeviceAnalysisExceptionStatus.ENDED, cancelled.getStatus());
        assertEquals("run_cancel", cancelled.getEndReason());
        assertEquals(0, temporaryExceptionService.size());

        DiagnosticRun expiring = startAnalysis("device-1", 300L);
        clock.advanceSeconds(2);
        recorder.recordFilterDecision("device-1", "expirerun.example", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        service.createException(expiring.getId(), new DeviceAnalysisExceptionRequest("expirerun.example", 1L, 300L),
                DiagnosticActor.adminconsole());
        clock.advanceSeconds(301);
        DiagnosticRun expiredRun = runService.getRun(expiring.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expiredRun.getState());
        assertNotNull(expiredRun.getException());
        assertFalse(expiredRun.getException().isActive());
        assertEquals(0, temporaryExceptionService.size());
    }

    private void assertNoForbiddenKeys(com.fasterxml.jackson.databind.JsonNode node, Set<String> forbidden) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            java.util.Iterator<String> names = node.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                assertFalse(forbidden.contains(name), "forbidden key in response: " + name);
                assertNoForbiddenKeys(node.get(name), forbidden);
            }
        } else if (node.isArray()) {
            for (com.fasterxml.jackson.databind.JsonNode child : node) {
                assertNoForbiddenKeys(child, forbidden);
            }
        }
    }

    @Test
    void manualDeleteIsRestrictedToDeviceAnalysisAndOtherToolJobsStayUntouched() {
        List<String> tools = List.of("SYSTEM_INFO", "MANUAL_RECORDING", "PF_DOMAIN_RECORDING", "DIAGNOSTICS_REPORT");
        for (String tool : tools) {
            java.util.concurrent.atomic.AtomicInteger cancels = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.atomic.AtomicInteger ends = new java.util.concurrent.atomic.AtomicInteger();
            runService.registerRunner(tool, new DiagnosticToolRunner() {
                @Override public void onStart(DiagnosticRun run) { }
                @Override public void onEnd(DiagnosticRun run) { ends.incrementAndGet(); }
                @Override public void onCancel(DiagnosticRun run) { cancels.incrementAndGet(); }
                @Override public void onExpire(DiagnosticRun run) { cancels.incrementAndGet(); }
                @Override public void onInterrupt(DiagnosticRun run) { cancels.incrementAndGet(); }
            });
            String deviceId = DiagnosticToolRegistry.MANUAL_RECORDING.equals(tool)
                    || DiagnosticToolRegistry.PF_DOMAIN_RECORDING.equals(tool) ? "device-1" : null;
            DiagnosticRun run = runService.startRun(new DiagnosticRunRequest(tool, deviceId, null, null),
                    DiagnosticActor.adminconsole());
            assertTrue(run.getState().isActive());
            BadRequestException rejected = assertThrows(BadRequestException.class,
                    () -> runService.deleteRun(run.getId(), DiagnosticActor.adminconsole()));
            assertTrue(rejected.getMessage().contains("invalidTool"));
            // run and its runner/job remain tracked and active, no runner callback was invoked
            assertEquals(DiagnosticRunState.RUNNING, runService.getRun(run.getId()).getState());
            assertEquals(0, cancels.get());
            assertEquals(0, ends.get());
            // normal cancel still performs runner cleanup and the finished run stays retained
            DiagnosticRun cancelled = runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());
            assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
            assertEquals(1, cancels.get());
            assertThrows(BadRequestException.class, () -> runService.deleteRun(run.getId(),
                    DiagnosticActor.adminconsole()));
            assertNotNull(runService.getRun(run.getId()));
        }
        // active/finished DEVICE_ANALYSIS remains deletable, with proper cancel cleanup when active
        java.util.concurrent.atomic.AtomicInteger analysisCancels = new java.util.concurrent.atomic.AtomicInteger();
        runService.registerRunner(DiagnosticToolRegistry.DEVICE_ANALYSIS, new DiagnosticToolRunner() {
            @Override public void onStart(DiagnosticRun run) { }
            @Override public void onEnd(DiagnosticRun run) { }
            @Override public void onCancel(DiagnosticRun run) { analysisCancels.incrementAndGet(); }
            @Override public void onExpire(DiagnosticRun run) { analysisCancels.incrementAndGet(); }
            @Override public void onInterrupt(DiagnosticRun run) { analysisCancels.incrementAndGet(); }
        });
        DiagnosticRun active = startAnalysis("device-2", null);
        clock.advanceSeconds(2);
        recorder.recordFilterDecision("device-2", "delete.example", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        service.createException(active.getId(), new DeviceAnalysisExceptionRequest("delete.example", 1L, 300L),
                DiagnosticActor.adminconsole());
        runService.deleteRun(active.getId(), DiagnosticActor.adminconsole());
        assertEquals(1, analysisCancels.get());
        assertFalse(recorder.isCapturingDevice("device-2"));
        assertEquals(0, temporaryExceptionService.size());
        assertThrows(NotFoundException.class, () -> runService.getRun(active.getId()));
        String audit = auditStore.list(200).stream().map(a -> a.getAction()).collect(java.util.stream.Collectors.toList()).toString();
        assertTrue(audit.contains("CANCEL"));
        assertTrue(audit.contains("DELETE"));
    }

    @Test
    void comparisonWindowsAreClampedForPreStartAndRetainedFinishedMarkers() {
        DiagnosticRun run = startDefaultAnalysis();
        clock.advanceSeconds(10);
        // retroactive marker within pre-roll, before run start
        Instant preStart = run.getStartedAt().minusSeconds(60);
        DiagnosticMarkersResponse markerResponse = runService.addMarker(run.getId(),
                new DiagnosticMarkerRequest(preStart.toString(), "vor-start"), DiagnosticActor.adminconsole());
        assertNotNull(markerResponse.getMarkers().get(0));
        DeviceAnalysisComparisonResponse pre = service.getComparison(run.getId(), "marker", 60);
        assertTrue(pre.isAvailable());
        Instant beforeFrom = Instant.parse((String) pre.getBefore().get("from"));
        Instant beforeTo = Instant.parse((String) pre.getBefore().get("to"));
        Instant duringFrom = Instant.parse((String) pre.getDuring().get("from"));
        Instant duringTo = Instant.parse((String) pre.getDuring().get("to"));
        assertEquals(run.getStartedAt(), beforeFrom);
        assertEquals(run.getStartedAt(), beforeTo);
        assertFalse(beforeFrom.isAfter(beforeTo));
        assertEquals(run.getStartedAt(), duringFrom);
        assertFalse(duringFrom.isAfter(duringTo));
        assertFalse(duringTo.isAfter(run.getEndsAt()));

        // finish run, select a marker at/near run end and keep during window within run finish/time
        clock.advanceSeconds(5);
        runService.endRun(run.getId(), DiagnosticActor.adminconsole());
        DiagnosticRun finished = runService.getRun(run.getId());
        DiagnosticMarkersResponse late = runService.addMarker(run.getId(),
                new DiagnosticMarkerRequest(finished.getFinishedAt().toString(), "ende"), DiagnosticActor.adminconsole());
        DiagnosticRunMarker lateMarker = late.getMarkers().stream()
                .filter(m -> "ende".equals(m.getLabel())).findFirst().orElseThrow();
        runService.setReferenceMarker(run.getId(), lateMarker.getId(), DiagnosticActor.adminconsole());
        DeviceAnalysisComparisonResponse end = service.getComparison(run.getId(), "marker", 60);
        assertTrue(end.isAvailable());
        assertEquals("marker", end.getSplit().get("source"));
        Instant endDuringFrom = Instant.parse((String) end.getDuring().get("from"));
        Instant endDuringTo = Instant.parse((String) end.getDuring().get("to"));
        Instant endBeforeFrom = Instant.parse((String) end.getBefore().get("from"));
        Instant endBeforeTo = Instant.parse((String) end.getBefore().get("to"));
        assertEquals(finished.getFinishedAt(), endDuringFrom);
        assertEquals(finished.getFinishedAt(), endDuringTo);
        assertFalse(endDuringTo.isAfter(finished.getFinishedAt()));
        assertFalse(endDuringTo.isAfter(clock.instant()));
        assertFalse(endBeforeFrom.isAfter(endBeforeTo));
        assertFalse(endBeforeTo.isAfter(finished.getFinishedAt()));
    }

    private DeviceAnalysisSource sourceOf(DeviceAnalysisSummary summary, DeviceEventStage stage) {
        return summary.getSources().stream().filter(s -> s.getStage() == stage).findFirst().orElseThrow();
    }

    @Test
    void torStageIsMeasuredWhenTorDoktorInstrumentationEmitsSummaryEvents() {
        Device routed = new Device();
        routed.setId("device-2");
        routed.setName("Tor Device");
        routed.setEnabled(true);
        routed.setUseAnonymizationService(true);
        when(deviceService.getDeviceById("device-2")).thenReturn(routed);
        routed.setRouteThroughTor(true);
        DiagnosticRun run = startAnalysis("device-2", null);
        clock.advanceSeconds(2);
        recorder.recordTorSummary("device-2", "over_tor", 25L, "tor-probe");
        DeviceAnalysisSummary summary = service.getSummary(run.getId());
        DeviceAnalysisSource tor = sourceOf(summary, DeviceEventStage.TOR);
        assertEquals("measured", tor.getStatus());
        assertNull(tor.getReason());
        assertEquals(1, tor.getCount());
        assertEquals(1, summary.getCountsByStage().get("TOR"));
        runService.endRun(run.getId(), DiagnosticActor.adminconsole());
    }

    @Test
    void markersCanBeRenamedRemovedAndReferenceChangedWhileContentFree() throws Exception {
        DiagnosticRun run = startDefaultAnalysis();
        clock.advanceSeconds(2);
        DiagnosticMarkersResponse first = runService.addMarker(run.getId(),
                new DiagnosticMarkerRequest(null, "erster"), DiagnosticActor.adminconsole());
        DiagnosticRunMarker m1 = first.getMarkers().get(0);
        assertTrue(m1.getReference());
        clock.advanceSeconds(1);
        DiagnosticMarkersResponse second = runService.addMarker(run.getId(),
                new DiagnosticMarkerRequest(null, "zweiter"), DiagnosticActor.adminconsole());
        DiagnosticRunMarker m2 = second.getMarkers().stream().filter(m -> !m.getId().equals(m1.getId())).findFirst().orElseThrow();
        assertFalse(m2.getReference());

        DiagnosticMarkersResponse referenced = runService.setReferenceMarker(run.getId(), m2.getId(),
                DiagnosticActor.adminconsole());
        assertTrue(referenced.getMarkers().stream().anyMatch(m -> m.getId().equals(m2.getId()) && m.getReference()));
        assertTrue(referenced.getMarkers().stream().anyMatch(m -> m.getId().equals(m1.getId()) && !m.getReference()));

        DiagnosticMarkersResponse renamed = runService.renameMarker(run.getId(), m1.getId(), "neu",
                DiagnosticActor.adminconsole());
        assertEquals("neu", renamed.getMarkers().stream().filter(m -> m.getId().equals(m1.getId())).findFirst().orElseThrow().getLabel());

        DiagnosticMarkersResponse removed = runService.removeMarker(run.getId(), m2.getId(),
                DiagnosticActor.adminconsole());
        assertEquals(1, removed.getMarkers().size());
        assertNull(removed.getRun().getReferenceMarkerId());
        assertTrue(removed.getMarkers().get(0).getReference());

        // marker events remain in events/timeline, labels never leak into events or audit
        DiagnosticEventsResponse events = runService.listEvents(run.getId(),
                new DiagnosticEventQuery(0L, DeviceEventStage.PLAYBACK_MARKER, null, 100));
        assertEquals(2, events.getEvents().size());
        String eventsJson = mapper.writeValueAsString(events);
        assertFalse(eventsJson.contains("erster") || eventsJson.contains("zweiter") || eventsJson.contains("neu"));
        DiagnosticAuditResponse audit = runService.listAudit(100);
        String auditJson = mapper.writeValueAsString(audit);
        assertTrue(auditJson.contains("MARKER_RENAME"));
        assertTrue(auditJson.contains("MARKER_REMOVE"));
        assertTrue(auditJson.contains("MARKER_REFERENCE"));
        assertFalse(auditJson.contains("erster") || auditJson.contains("neu") || auditJson.contains("music.amazon.de"));
        assertThrows(NotFoundException.class, () -> runService.renameMarker(run.getId(), "marker-0000000000000000", "x",
                DiagnosticActor.adminconsole()));
    }

    @Test
    void exceptionLifecycleClampsToRunEndRejectsSecondAndEndsOnRunEnd() throws Exception {
        DiagnosticRun run = startAnalysis("device-1", 300L); // run ends at +300s
        clock.advanceSeconds(10);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "rule", 7, "Ads", 3, null, "pattern");
        recorder.recordDnsQuery("device-1", "allowed.example", "A", "request-handler");

        assertThrows(BadRequestException.class, () -> service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("https://music.amazon.de/path?q=1", 1L, 300L),
                DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("music.amazon.de", 2L, 300L), DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("allowed.example", 1L, 300L), DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("music.amazon.de", 1L, 120L), DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("music.amazon.de", 1L, 3600L), DiagnosticActor.adminconsole()));

        DeviceAnalysisExceptionResponse created = service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("music.amazon.de", 1L, 1800L), DiagnosticActor.adminconsole());
        DeviceAnalysisException ex = created.getException();
        assertEquals(DeviceAnalysisExceptionStatus.ACTIVE, ex.getStatus());
        assertEquals("music.amazon.de", ex.getTarget());
        assertEquals("device-1", ex.getDeviceId());
        assertEquals(run.getEndsAt(), ex.getEndsAt());
        assertEquals(1800L, ex.getRequestedDurationSeconds());
        assertEquals(Duration.between(ex.getCreatedAt(), run.getEndsAt()).getSeconds(), ex.getDurationSeconds());
        assertEquals("Device device-1", created.getDeviceName());
        assertTrue(temporaryExceptionService.isExempt("device-1", "music.amazon.de"));
        assertFalse(temporaryExceptionService.isExempt("device-1", "other.example"));
        assertFalse(temporaryExceptionService.isExempt("device-2", "music.amazon.de"));
        assertTrue(service.getException(run.getId()).getException().isActive());
        assertEquals(ex.getTarget(), runService.getRun(run.getId()).getException().getTarget());

        assertThrows(ConflictException.class, () -> service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("music.amazon.de", 1L, 300L), DiagnosticActor.adminconsole()));

        DeviceAnalysisExceptionResponse ended = service.endException(run.getId(), ex.getId(),
                DiagnosticActor.adminconsole());
        assertEquals(DeviceAnalysisExceptionStatus.ENDED, ended.getException().getStatus());
        assertEquals("manual", ended.getException().getEndReason());
        assertFalse(temporaryExceptionService.isExempt("device-1", "music.amazon.de"));

        // second exception after end is rejected: one exception per run
        assertThrows(ConflictException.class, () -> service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("music.amazon.de", 1L, 300L), DiagnosticActor.adminconsole()));
        runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());

        // run end ends an active exception with run_end
        DiagnosticRun run2 = startAnalysis("device-1", null);
        clock.advanceSeconds(5);
        recorder.recordFilterDecision("device-1", "blocked.example", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        DeviceAnalysisException ex2 = service.createException(run2.getId(),
                new DeviceAnalysisExceptionRequest("blocked.example", 1L, 300L), DiagnosticActor.adminconsole()).getException();
        runService.endRun(run2.getId(), DiagnosticActor.adminconsole());
        DeviceAnalysisException afterEnd = runService.getRun(run2.getId()).getException();
        assertEquals(DeviceAnalysisExceptionStatus.ENDED, afterEnd.getStatus());
        assertEquals("run_end", afterEnd.getEndReason());
        assertFalse(temporaryExceptionService.isExempt("device-1", "blocked.example"));
        assertTrue(runService.listEvents(run2.getId(), new DiagnosticEventQuery(0L, DeviceEventStage.EXCEPTION, null, 100))
                .getEvents().stream().anyMatch(e -> "exception_ended".equals(e.getDecision())));
        String auditJson = mapper.writeValueAsString(runService.listAudit(200));
        assertFalse(auditJson.contains("blocked.example") || auditJson.contains("music.amazon.de"));
        assertTrue(auditJson.contains("EXCEPTION"));
    }

    @Test
    void exceptionExpiresLazilySchedulerAndOnDevModeAndRestartAndClear() throws Exception {
        DiagnosticRun run = startDefaultAnalysis();
        clock.advanceSeconds(2);
        recorder.recordFilterDecision("device-1", "expire.example", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        DeviceAnalysisException ex = service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("expire.example", 1L, 60L), DiagnosticActor.adminconsole()).getException();
        assertTrue(temporaryExceptionService.isExempt("device-1", "expire.example"));
        clock.advanceSeconds(61);
        // lazy check on decision path expires and deactivates
        assertFalse(temporaryExceptionService.isExempt("device-1", "expire.example"));
        assertEquals(0, temporaryExceptionService.size());
        DeviceAnalysisException expired = runService.getRun(run.getId()).getException();
        assertEquals(DeviceAnalysisExceptionStatus.EXPIRED, expired.getStatus());
        assertEquals("expired", expired.getEndReason());
        assertNotNull(expired.getEndedAt());
        assertTrue(runService.listEvents(run.getId(), new DiagnosticEventQuery(0L, DeviceEventStage.EXCEPTION, null, 100))
                .getEvents().stream().anyMatch(e -> "exception_expired".equals(e.getDecision())));
        runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());

        // scheduler maintenance expiration
        DiagnosticRun run2 = startAnalysis("device-1", null);
        clock.advanceSeconds(2);
        recorder.recordFilterDecision("device-1", "sched.example", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        service.createException(run2.getId(),
                new DeviceAnalysisExceptionRequest("sched.example", 1L, 60L), DiagnosticActor.adminconsole());
        clock.advanceSeconds(61);
        runService.runMaintenance();
        assertEquals(DeviceAnalysisExceptionStatus.EXPIRED, runService.getRun(run2.getId()).getException().getStatus());
        assertEquals(0, temporaryExceptionService.size());
        runService.cancelRun(run2.getId(), DiagnosticActor.adminconsole());

        // developer mode deactivation cancels and clears active exception + keys
        DiagnosticRun run3 = startAnalysis("device-1", null);
        clock.advanceSeconds(2);
        recorder.recordFilterDecision("device-1", "devmode.example", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        service.createException(run3.getId(),
                new DeviceAnalysisExceptionRequest("devmode.example", 1L, 300L), DiagnosticActor.adminconsole());
        assertTrue(temporaryExceptionService.size() > 0);
        developerModeActive.set(false);
        teardownListener.get().run();
        assertEquals(0, temporaryExceptionService.size());
        assertThrows(NotFoundException.class, () -> runService.getRun(run3.getId()));

        // restart recovery marks persisted exception ended and clears in-memory override
        developerModeActive.set(true);
        DiagnosticRun run4 = startAnalysis("device-1", null);
        clock.advanceSeconds(2);
        recorder.recordFilterDecision("device-1", "restart.example", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        service.createException(run4.getId(),
                new DeviceAnalysisExceptionRequest("restart.example", 1L, 300L), DiagnosticActor.adminconsole());
        // simulate restart: fresh recorder + run service + device analysis service
        recorder.flush();
        recorder.shutdown();
        recorderExecutor.shutdownNow();
        recorderExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-analysis-service-test-restart");
            t.setDaemon(true);
            return t;
        });
        DeviceEventRecorder restartedRecorder = new DeviceEventRecorder(store, mapper, clock, recorderExecutor,
                5000, 2097152L, 500, 120L);
        TemporaryExceptionService restartedExceptions = new TemporaryExceptionService(clock);
        DiagnosticRunService restartedRuns = new DiagnosticRunService(registry, store, analysisWindow, deviceService,
                modeService, new DiagnosticRunAuditLog(), auditStore, restartedRecorder, clock, TTL, 2, 30L, 20, 120L,
                scheduler);
        DeviceAnalysisService restartedService = new DeviceAnalysisService(restartedRuns, store, restartedRecorder,
                restartedExceptions, deviceService, filterManager, domainBlacklistService,
                new DiagnosticRunAuditLog(), auditStore, clock, mapper, 500);
        assertTrue(restartedExceptions.size() == 0);
        restartedRuns.recoverInterruptedRuns();
        DiagnosticRun recovered = restartedRuns.getRun(run4.getId());
        assertEquals(DiagnosticRunState.INTERRUPTED, recovered.getState());
        assertEquals(DeviceAnalysisExceptionStatus.ENDED, recovered.getException().getStatus());
        assertEquals("restart", recovered.getException().getEndReason());
        assertEquals(0, restartedExceptions.size());
        restartedService.getSummary(run4.getId());
        restartedRecorder.shutdown();
        recorder = restartedRecorder;
    }

    @Test
    void p42TlsAndQuicSinkEventsFlowIntoSummaryTimelineAndComparison() throws Exception {
        org.eblocker.server.common.recorder.DeviceEventInstrumentationRegistry sinkRegistry =
                new org.eblocker.server.common.recorder.DeviceEventInstrumentationRegistry(clock);
        recorder.setInstrumentationRegistry(sinkRegistry);
        DiagnosticRun run = startDefaultAnalysis();
        DeviceAnalysisSummary unregistered = service.getSummary(run.getId());
        assertEquals("missing", sourceOf(unregistered, DeviceEventStage.TLS_HANDSHAKE).getStatus());
        assertEquals("not_instrumented", sourceOf(unregistered, DeviceEventStage.TLS_HANDSHAKE).getReason());
        assertEquals("not_instrumented", sourceOf(unregistered, DeviceEventStage.QUIC).getReason());
        assertEquals("not_instrumented", sourceOf(unregistered, DeviceEventStage.DNS_CNAME).getReason());

        sinkRegistry.recordHeartbeat(org.eblocker.server.common.recorder.DeviceEventInstrumentationRegistry.SOURCE_TLS_FORWARDER,
                clock.millis());
        sinkRegistry.recordHeartbeat(org.eblocker.server.common.recorder.DeviceEventInstrumentationRegistry.SOURCE_QUIC_PROXY,
                clock.millis());
        DeviceAnalysisSummary registered = service.getSummary(run.getId());
        assertEquals("missing", sourceOf(registered, DeviceEventStage.TLS_HANDSHAKE).getStatus());
        assertEquals("no_data", sourceOf(registered, DeviceEventStage.TLS_HANDSHAKE).getReason());
        assertEquals("no_data", sourceOf(registered, DeviceEventStage.QUIC).getReason());
        assertEquals("not_instrumented", sourceOf(registered, DeviceEventStage.DNS_CNAME).getReason());

        clock.advanceSeconds(5);
        for (int i = 0; i < 3; i++) {
            recorder.recordExternalEvent("device-1", DeviceEventStage.TLS_HANDSHAKE, "music.example",
                    443, "tcp", 20L + i, "ok", "tls-forwarder", clock.instant());
            recorder.recordExternalEvent("device-1", DeviceEventStage.QUIC, "music.example",
                    443, "quic", 10L + i, "allowed", "quic-proxy", clock.instant());
            clock.advanceSeconds(1);
        }
        runService.addMarker(run.getId(), new DiagnosticMarkerRequest(null, "Start"),
                DiagnosticActor.adminconsole());
        for (int i = 0; i < 3; i++) {
            recorder.recordExternalEvent("device-1", DeviceEventStage.TLS_HANDSHAKE, "music.example",
                    443, "tcp", 30L + i, i == 0 ? "timeout" : "ok", "tls-forwarder", clock.instant());
            recorder.recordExternalEvent("device-1", DeviceEventStage.QUIC, "music.example",
                    443, "quic", 12L + i, "error", "quic-proxy", clock.instant());
            clock.advanceSeconds(1);
        }

        DeviceAnalysisSummary summary = service.getSummary(run.getId());
        assertEquals(6, summary.getCountsByStage().get("TLS_HANDSHAKE"));
        assertEquals(6, summary.getCountsByStage().get("QUIC"));
        assertEquals("measured", sourceOf(summary, DeviceEventStage.TLS_HANDSHAKE).getStatus());
        assertEquals(6, sourceOf(summary, DeviceEventStage.TLS_HANDSHAKE).getCount());
        assertEquals("measured", sourceOf(summary, DeviceEventStage.QUIC).getStatus());
        assertEquals(6, sourceOf(summary, DeviceEventStage.QUIC).getCount());
        assertNotNull(summary.getFirstErrorAfterMarker());
        assertEquals("TLS_HANDSHAKE", summary.getFirstErrorAfterMarker().get("stage"));

        DeviceAnalysisTimelineResponse timeline = service.getTimeline(run.getId(), 10000L);
        @SuppressWarnings("unchecked")
        Map<String, Object> group = timeline.getGroups().stream()
                .map(entry -> (Map<String, Object>) entry)
                .filter(entry -> "music.example".equals(entry.get("domain")))
                .findFirst().orElseThrow();
        @SuppressWarnings("unchecked")
        Map<String, Integer> stageCounts = (Map<String, Integer>) group.get("stageCounts");
        assertEquals(6, stageCounts.get("TLS_HANDSHAKE"));
        assertEquals(6, stageCounts.get("QUIC"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> connections = (List<Map<String, Object>>) group.get("connections");
        assertEquals(12, connections.size());
        assertTrue(connections.stream().anyMatch(c -> "TLS_HANDSHAKE".equals(c.get("stage"))
                && "tcp".equals(c.get("transport")) && Integer.valueOf(443).equals(c.get("port"))));
        assertTrue(connections.stream().anyMatch(c -> "QUIC".equals(c.get("stage"))
                && "quic".equals(c.get("transport")) && "error".equals(c.get("decision"))));

        DeviceAnalysisComparisonResponse comparison = service.getComparison(run.getId(), "auto", 60);
        assertTrue(comparison.isAvailable());
        @SuppressWarnings("unchecked")
        Map<String, Object> tls = (Map<String, Object>) comparison.getMetrics().get("tls");
        assertEquals("measured", tls.get("status"));
        @SuppressWarnings("unchecked")
        Map<String, Object> tlsBefore = (Map<String, Object>) tls.get("before");
        @SuppressWarnings("unchecked")
        Map<String, Object> tlsDuring = (Map<String, Object>) tls.get("during");
        assertEquals(3, ((Number) tlsBefore.get("handshakes")).intValue());
        assertEquals(3, ((Number) tlsDuring.get("handshakes")).intValue());
        @SuppressWarnings("unchecked")
        Map<String, Object> quic = (Map<String, Object>) comparison.getMetrics().get("quic");
        assertEquals("measured", quic.get("status"));
        assertTrue(comparison.getMissing().stream().noneMatch(m -> "QUIC".equals(m.get("stage"))));
        assertTrue(comparison.getMissing().stream().noneMatch(m -> "TLS_HANDSHAKE".equals(m.get("stage"))));
        String json = mapper.writeValueAsString(timeline);
        assertFalse(json.contains("203.0.113.5"));
        assertFalse(json.contains("SECRET"));
    }

    @Test
    void comparisonReportsBeforeDuringDeltasInsufficientAndMissing() {
        DiagnosticRun run = startDefaultAnalysis();
        clock.advanceSeconds(30);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern", "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(10);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern", "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(10);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern", "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(40); // now t+90, create exception at t+90
        DeviceAnalysisException ex = service.createException(run.getId(),
                new DeviceAnalysisExceptionRequest("music.amazon.de", 1L, 300L), DiagnosticActor.adminconsole()).getException();
        clock.advanceSeconds(10);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "allowed", "pattern", "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(10);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "allowed", "pattern", "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(10);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "allowed", "pattern", "r", 7, "Ads", 3, null, "pattern");

        DeviceAnalysisComparisonResponse comparison = service.getComparison(run.getId(), "auto", 60);
        assertTrue(comparison.isAvailable());
        assertEquals("exception", comparison.getSplit().get("source"));
        assertEquals(ex.getCreatedAt().toString(), comparison.getSplit().get("at"));
        @SuppressWarnings("unchecked")
        Map<String, Object> decisions = (Map<String, Object>) comparison.getMetrics().get("decisions");
        @SuppressWarnings("unchecked")
        Map<String, Object> before = (Map<String, Object>) decisions.get("before");
        @SuppressWarnings("unchecked")
        Map<String, Object> during = (Map<String, Object>) decisions.get("during");
        @SuppressWarnings("unchecked")
        Map<String, Object> delta = (Map<String, Object>) decisions.get("delta");
        assertEquals(3, ((Number) before.get("blocked")).intValue());
        assertEquals(0, ((Number) before.get("allowed")).intValue());
        assertEquals(0, ((Number) during.get("blocked")).intValue());
        assertEquals(3, ((Number) during.get("allowed")).intValue());
        assertEquals(-3, ((Number) delta.get("blocked")).intValue());
        assertEquals(3, ((Number) delta.get("allowed")).intValue());
        assertEquals(false, decisions.get("insufficientData"));
        assertEquals("measured", decisions.get("status"));
        @SuppressWarnings("unchecked")
        Map<String, Object> tls = (Map<String, Object>) comparison.getMetrics().get("tls");
        assertEquals("missing", tls.get("status"));
        assertEquals("not_instrumented", tls.get("reason"));
        assertTrue(comparison.isInsufficientData()); // latency/aborts/tcp lack samples
        assertTrue(comparison.getMissing().stream().anyMatch(m -> "QUIC".equals(m.get("stage"))));
        assertTrue(comparison.getMissing().stream().anyMatch(m -> "TLS_HANDSHAKE".equals(m.get("stage"))));
        assertEquals(DeviceAnalysisService.KEY_COMPARISON_DESCRIPTIVE, comparison.getCaveatKey());

        runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());
        // too few samples -> insufficientData for decisions
        DiagnosticRun run2 = startDefaultAnalysis();
        clock.advanceSeconds(10);
        recorder.recordFilterDecision("device-1", "few.example", "blocked", "pattern", "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(40);
        service.createException(run2.getId(), new DeviceAnalysisExceptionRequest("few.example", 1L, 300L),
                DiagnosticActor.adminconsole());
        clock.advanceSeconds(5);
        recorder.recordFilterDecision("device-1", "few.example", "allowed", "pattern", "r", 7, "Ads", 3, null, "pattern");
        DeviceAnalysisComparisonResponse few = service.getComparison(run2.getId(), "exception", 60);
        @SuppressWarnings("unchecked")
        Map<String, Object> fewDecisions = (Map<String, Object>) few.getMetrics().get("decisions");
        assertEquals(true, fewDecisions.get("insufficientData"));
        assertEquals("insufficient_data", fewDecisions.get("status"));
        runService.cancelRun(run2.getId(), DiagnosticActor.adminconsole());

        // no reference -> available false with no_reference
        DiagnosticRun run3 = startDefaultAnalysis();
        DeviceAnalysisComparisonResponse none = service.getComparison(run3.getId(), "auto", 60);
        assertFalse(none.isAvailable());
        assertEquals("no_reference", none.getReason());
        assertEquals(DeviceAnalysisService.KEY_COMPARISON_NO_REFERENCE, none.getReasonKey());
        assertTrue(none.isInsufficientData());
    }

    @Test
    void comparisonSplitAtReferenceMarkerAndValidation() {
        DiagnosticRun run = startDefaultAnalysis();
        clock.advanceSeconds(30);
        DiagnosticRunMarker marker = runService.addMarker(run.getId(),
                new DiagnosticMarkerRequest(null, "Wiedergabestart"), DiagnosticActor.adminconsole()).getMarkers().get(0);
        clock.advanceSeconds(10);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern", "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(20);
        DeviceAnalysisComparisonResponse comparison = service.getComparison(run.getId(), "marker", 60);
        assertTrue(comparison.isAvailable());
        assertEquals("marker", comparison.getSplit().get("source"));
        assertEquals(marker.getId(), comparison.getSplit().get("markerId"));
        assertEquals(marker.getAt().toString(), comparison.getSplit().get("at"));
        assertEquals(marker.getAt().toString(), comparison.getBefore().get("to"));
    }

    @Test
    void exportIsBoundedAuthenticatedMetadataOnlyAndDeleteRemovesEverything() throws Exception {
        DiagnosticRun run = startDefaultAnalysis();
        clock.advanceSeconds(2);
        recorder.recordDnsQuery("device-1", "music.amazon.de", "A", "request-handler");
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "||music.amazon.de^", 7, "Ads", 3, null, "pattern");
        runService.addMarker(run.getId(), new DiagnosticMarkerRequest(null, "Wiedergabestart"),
                DiagnosticActor.adminconsole());
        DeviceAnalysisService.ExportPayload payload = service.export(run.getId());
        assertTrue(payload.getBody().length <= DeviceAnalysisService.MAX_EXPORT_BYTES);
        assertEquals(3, payload.getIncludedEventCount());
        assertFalse(payload.isTruncated());
        assertTrue(payload.getFilename().endsWith(".json"));
        Map<?, ?> doc = mapper.readValue(payload.getBody(), Map.class);
        assertEquals("eblocker-device-analysis", doc.get("format"));
        assertEquals(DeviceAnalysisService.KEY_EXPORT_NOT_IN_REPORT, doc.get("noteKey"));
        String json = mapper.writeValueAsString(doc);
        assertFalse(json.contains("SECRET_PATH"));
        assertTrue(json.contains("music.amazon.de"));

        // bounded export truncates when the encoded event payload exceeds the cap
        DiagnosticRun bigRun = startAnalysis("device-2", null);
        clock.advanceSeconds(2);
        String longRule = "x".repeat(500);
        for (int i = 0; i < 4500; i++) {
            recorder.recordFilterDecision("device-2", "many.example", "blocked", "pattern",
                    longRule, 7, "L".repeat(200), 3, null, "pattern");
            recorder.recordDnsQuery("device-2", "many.example", "A", "request-handler");
        }
        DeviceAnalysisService.ExportPayload bounded = service.export(bigRun.getId());
        assertTrue(bounded.getBody().length <= DeviceAnalysisService.MAX_EXPORT_BYTES);
        assertTrue(bounded.isTruncated());
        assertTrue(bounded.getIncludedEventCount() < bounded.getTotalEventCount());

        // manual delete removes run, events, markers, exception override and audits DELETE
        long retainedBlockedSeq = recorder.listAllEvents(runService.getRun(bigRun.getId())).stream()
                .filter(e -> e.getStage() == DeviceEventStage.FILTER_DECISION && "blocked".equals(e.getDecision()))
                .findFirst().orElseThrow().getSeq();
        service.createException(bigRun.getId(), new DeviceAnalysisExceptionRequest("many.example", retainedBlockedSeq, 300L),
                DiagnosticActor.adminconsole());
        assertTrue(temporaryExceptionService.size() > 0);
        runService.deleteRun(bigRun.getId(), DiagnosticActor.adminconsole());
        assertThrows(NotFoundException.class, () -> runService.getRun(bigRun.getId()));
        assertFalse(store.find(bigRun.getId()).isPresent());
        assertTrue(store.listEventJson(bigRun.getId()).isEmpty());
        assertEquals(0, temporaryExceptionService.size());
        assertTrue(mapper.writeValueAsString(runService.listAudit(200)).contains("DELETE"));
    }

    @Test
    void finishedRunRetainsResultAndTimelineUntilTtlAndExpiresTo404() {
        DiagnosticRun run = startAnalysis("device-1", null);
        clock.advanceSeconds(2);
        recorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        DiagnosticRun ended = runService.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.COMPLETED, ended.getState());
        assertNotNull(ended.getResult());
        assertEquals("deviceAnalysis", ended.getResult().get("kind"));
        assertTrue(ended.getResultAvailable());
        assertEquals(1, ((Number) ended.getResult().get("eventCount")).intValue());
        assertNotNull(ended.getResultLinks().get("timeline"));
        assertEquals(1, service.getSummary(run.getId()).getEventCount());
        assertEquals(1, service.getTimeline(run.getId(), 2000L).getGroups().size());

        clock.advanceSeconds(TTL + 61);
        assertThrows(NotFoundException.class, () -> service.getSummary(run.getId()));
        assertFalse(store.find(run.getId()).isPresent());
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
