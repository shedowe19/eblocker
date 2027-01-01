package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.blacklist.DomainFilter;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.recorder.DeviceEvent;
import org.eblocker.server.common.recorder.DeviceEventAvailability;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventSanitizer;
import org.eblocker.server.common.recorder.DeviceEventStage;
import org.eblocker.server.common.recorder.DeviceEventStageAvailability;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterStore;
import org.eblocker.server.icap.filter.FilterStoreConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * P4 (#99) temporary device analysis backend: read-time timeline/summary/
 * comparison, bounded temporary exception lifecycle, JSON export and
 * lifecycle hooks for the F3 run service.
 */
@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, initPriority = 25, allowUninitializedCalls = true)
public class DeviceAnalysisService implements DiagnosticRunService.DeviceAnalysisHook, PreparableDiagnosticToolRunner {

    public static final long DEFAULT_PROXIMITY_MS = 2000L;
    public static final long MIN_PROXIMITY_MS = 1L;
    public static final long MAX_PROXIMITY_MS = 10000L;
    public static final int DEFAULT_BEFORE_SECONDS = 60;
    public static final int MIN_BEFORE_SECONDS = 1;
    public static final int MAX_BEFORE_SECONDS = 300;
    public static final int MIN_SAMPLES = 3;
    public static final long DEFAULT_EXCEPTION_DURATION_SECONDS = 300L;
    public static final long MAX_EXCEPTION_DURATION_SECONDS = 1800L;
    public static final Set<Long> ALLOWED_EXCEPTION_DURATIONS = Set.of(60L, 300L, 600L, 900L, 1800L);
    public static final long MAX_EXPORT_BYTES = 4L * 1024L * 1024L;

    public static final String KEY_LIST_REMOVED = "adminconsole.diagnostics.deviceAnalysis.listRemoved";
    public static final String KEY_RULE_REMOVED = "adminconsole.diagnostics.deviceAnalysis.ruleRemoved";
    public static final String KEY_NO_MEASUREMENT = "adminconsole.diagnostics.deviceAnalysis.noMeasurement";
    public static final String KEY_COMPARISON_INSUFFICIENT = "adminconsole.diagnostics.deviceAnalysis.comparison.insufficientData";
    public static final String KEY_COMPARISON_NO_REFERENCE = "adminconsole.diagnostics.deviceAnalysis.comparison.noReference";
    public static final String KEY_COMPARISON_DESCRIPTIVE = "adminconsole.diagnostics.deviceAnalysis.comparison.descriptiveOnly";
    public static final String KEY_EXPORT_NOT_IN_REPORT = "adminconsole.diagnostics.deviceAnalysis.export.notIncludedInReport";

    private static final Logger log = LoggerFactory.getLogger(DeviceAnalysisService.class);
    private static final String ERROR_INVALID_TOOL = DiagnosticRunService.ERROR_INVALID_TOOL;
    private static final String ERROR_INVALID_EXCEPTION = DiagnosticRunService.ERROR_INVALID_EXCEPTION;
    private static final String ERROR_CONFLICT_EXCEPTION = DiagnosticRunService.ERROR_CONFLICT_EXCEPTION;
    private static final String ERROR_EXCEPTION_LIMIT = DiagnosticRunService.ERROR_EXCEPTION_LIMIT;
    private static final String ERROR_INVALID_STATE = DiagnosticRunService.ERROR_INVALID_STATE;
    private static final String ERROR_NOT_FOUND = DiagnosticRunService.ERROR_NOT_FOUND;

    private final DiagnosticRunService runService;
    private final DiagnosticRunStore store;
    private final DeviceEventRecorder eventRecorder;
    private final TemporaryExceptionService temporaryExceptionService;
    private final DeviceService deviceService;
    private final FilterManager filterManager;
    private final DomainBlacklistService domainBlacklistService;
    private final DiagnosticRunAuditLog auditLog;
    private final DiagnosticAuditStore auditStore;
    private final Clock clock;
    private final ObjectMapper objectMapper;
    private final int preRollMaxEvents;
    private final Executor preparationExecutor;
    private final SecureRandom secureRandom = new SecureRandom();

    @Inject
    public DeviceAnalysisService(DiagnosticRunService runService,
                                 DiagnosticRunStore store,
                                 DeviceEventRecorder eventRecorder,
                                 TemporaryExceptionService temporaryExceptionService,
                                 DeviceService deviceService,
                                 FilterManager filterManager,
                                 DomainBlacklistService domainBlacklistService,
                                 DiagnosticRunAuditLog auditLog,
                                 DiagnosticAuditStore auditStore,
                                 Clock clock,
                                 ObjectMapper objectMapper,
                                 @Named("analysis.run.preRollMaxEvents") int preRollMaxEvents,
                                 @Named("unlimitedCachePoolExecutor") Executor preparationExecutor) {
        this.runService = runService;
        this.store = store;
        this.eventRecorder = eventRecorder;
        this.temporaryExceptionService = temporaryExceptionService;
        this.deviceService = deviceService;
        this.filterManager = filterManager;
        this.domainBlacklistService = domainBlacklistService;
        this.auditLog = auditLog;
        this.auditStore = auditStore;
        this.clock = clock;
        this.objectMapper = objectMapper;
        this.preRollMaxEvents = preRollMaxEvents > 0 ? preRollMaxEvents : 500;
        this.preparationExecutor = preparationExecutor;
        registerHooks();
    }

    /**
     * Direct-construction constructor (tests/back-compat): preparation runs
     * on the calling thread. Production uses the injected async executor for
     * the short capture-arming handoff (typically only milliseconds; there is
     * no artificial delay). The preparing phase/pre-roll ring is bounded by
     * {@code analysis.run.preRollSeconds}/{@code preRollMaxEvents}; it bounds
     * events actually captured while PENDING rather than guaranteeing a
     * two-minute capture window before RUNNING.
     */
    public DeviceAnalysisService(DiagnosticRunService runService,
                                 DiagnosticRunStore store,
                                 DeviceEventRecorder eventRecorder,
                                 TemporaryExceptionService temporaryExceptionService,
                                 DeviceService deviceService,
                                 FilterManager filterManager,
                                 DomainBlacklistService domainBlacklistService,
                                 DiagnosticRunAuditLog auditLog,
                                 DiagnosticAuditStore auditStore,
                                 Clock clock,
                                 ObjectMapper objectMapper,
                                 int preRollMaxEvents) {
        this(runService, store, eventRecorder, temporaryExceptionService, deviceService, filterManager,
                domainBlacklistService, auditLog, auditStore, clock, objectMapper, preRollMaxEvents,
                Runnable::run);
    }

    @SubSystemInit
    public void init() {
        registerHooks();
    }

    private void registerHooks() {
        if (runService != null) {
            runService.setDeviceAnalysisHook(this);
            runService.registerRunner(DiagnosticToolRegistry.DEVICE_ANALYSIS, this);
        }
        if (temporaryExceptionService != null) {
            temporaryExceptionService.setExpiryListener(active -> {
                try {
                    runService.getRun(active.getRunId());
                } catch (RuntimeException ignored) {
                    // run removed/expired or gated: map entry is already gone
                }
            });
        }
    }

    // ---------------------------------------------------------------------
    // Read APIs: timeline, summary, comparison, exception state, export
    // ---------------------------------------------------------------------

    public DeviceAnalysisSummary getSummary(String runId) {
        DiagnosticRun run = loadDeviceAnalysisRun(runId);
        List<DeviceEvent> events = readEvents(run);
        int dropped = droppedFor(run);
        List<DiagnosticRunMarker> markers = runService.markersWithReference(run);
        return buildSummary(run, events, dropped, markers);
    }

    public DeviceAnalysisTimelineResponse getTimeline(String runId, long proximityMs) {
        long safeProximity = Math.max(MIN_PROXIMITY_MS, Math.min(MAX_PROXIMITY_MS, proximityMs));
        DiagnosticRun run = loadDeviceAnalysisRun(runId);
        List<DeviceEvent> events = readEvents(run);
        int dropped = droppedFor(run);
        List<DiagnosticRunMarker> markers = runService.markersWithReference(run);
        DeviceAnalysisSummary summary = buildSummary(run, events, dropped, markers);

        Map<String, Map<String, Object>> ruleCache = new HashMap<>();
        List<Map<String, Object>> entries = new ArrayList<>();
        List<Map<String, Object>> groups = new ArrayList<>();
        Map<String, Map<String, Object>> lastGroupByDeviceDomain = new HashMap<>();

        for (DeviceEvent event : events) {
            DeviceAnalysisEventView view = new DeviceAnalysisEventView(event,
                    event.getRule() != null ? ruleCache.computeIfAbsent(ruleKey(event), k -> resolveRule(event.getRule())) : null);
            if (event.getDomain() == null) {
                Map<String, Object> standalone = new LinkedHashMap<>();
                standalone.put("kind", "event");
                standalone.put("seq", event.getSeq());
                standalone.put("event", view);
                entries.add(standalone);
                continue;
            }
            String key = event.getDeviceId() + "|" + event.getDomain();
            Map<String, Object> group = lastGroupByDeviceDomain.get(key);
            if (group == null || !withinProximity(group, event, safeProximity)) {
                group = newOperationGroup(event);
                entries.add(group);
                groups.add(group);
                lastGroupByDeviceDomain.put(key, group);
            }
            attachEventToGroup(group, event, view);
        }

        int operationIndex = 0;
        for (Map<String, Object> group : groups) {
            operationIndex++;
            group.put("id", "op-" + String.format("%04d", operationIndex));
        }

        DeviceAnalysisTimelineResponse response = new DeviceAnalysisTimelineResponse();
        response.setRunId(run.getId());
        response.setTool(run.getTool());
        response.setState(run.getState() != null ? run.getState().name() : null);
        response.setDeviceId(run.getDeviceId());
        response.setStartedAt(run.getStartedAt());
        response.setEndsAt(run.getEndsAt());
        response.setFinishedAt(run.getFinishedAt());
        response.setContext(run.getContext());
        response.setProgress(run.getProgress());
        response.setException(run.getException());
        response.setMarkers(markers);
        response.setReferenceMarkerId(summary.getReferenceMarkerId());
        response.setSummary(summary);
        response.setAvailability(summary.getAvailability());
        response.setDropped(dropped);
        response.setProximityMs(safeProximity);
        response.setTimeline(new ArrayList<>(entries));
        response.setGroups(new ArrayList<>(groups));
        response.setGeneratedAt(clock.instant());
        return response;
    }

    private boolean withinProximity(Map<String, Object> group, DeviceEvent event, long proximityMs) {
        Instant ts = event.getTs();
        if (ts == null) {
            return false;
        }
        Instant startedAt = parseMapInstant(group.get("startedAt"));
        Instant endedAt = parseMapInstant(group.get("endedAt"));
        if (startedAt == null || endedAt == null) {
            return true;
        }
        Instant lo = startedAt.minusMillis(proximityMs);
        Instant hi = endedAt.plusMillis(proximityMs);
        return !ts.isBefore(lo) && !ts.isAfter(hi);
    }

    private static Instant parseMapInstant(Object value) {
        if (value instanceof Instant) {
            return (Instant) value;
        }
        if (value instanceof String) {
            try {
                return Instant.parse((String) value);
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private Map<String, Object> newOperationGroup(DeviceEvent first) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("kind", "operation");
        group.put("id", null);
        group.put("deviceId", first.getDeviceId());
        group.put("domain", first.getDomain());
        group.put("startedAt", first.getTs() != null ? first.getTs().toString() : null);
        group.put("endedAt", first.getTs() != null ? first.getTs().toString() : null);
        group.put("startSeq", first.getSeq());
        group.put("endSeq", first.getSeq());
        group.put("eventCount", 0);
        group.put("stageCounts", new LinkedHashMap<String, Integer>());
        group.put("cnameChain", new ArrayList<Map<String, Object>>());
        group.put("answers", new ArrayList<Map<String, Object>>());
        group.put("connections", new ArrayList<Map<String, Object>>());
        group.put("events", new ArrayList<DeviceAnalysisEventView>());
        return group;
    }

    @SuppressWarnings("unchecked")
    private void attachEventToGroup(Map<String, Object> group, DeviceEvent event, DeviceAnalysisEventView view) {
        if (event.getTs() != null) {
            Instant startedAt = parseMapInstant(group.get("startedAt"));
            Instant endedAt = parseMapInstant(group.get("endedAt"));
            if (startedAt == null || event.getTs().isBefore(startedAt)) {
                group.put("startedAt", event.getTs().toString());
            }
            if (endedAt == null || event.getTs().isAfter(endedAt)) {
                group.put("endedAt", event.getTs().toString());
            }
        }
        long startSeq = ((Number) group.get("startSeq")).longValue();
        long endSeq = ((Number) group.get("endSeq")).longValue();
        group.put("startSeq", Math.min(startSeq, event.getSeq()));
        group.put("endSeq", Math.max(endSeq, event.getSeq()));
        group.put("eventCount", ((Number) group.get("eventCount")).intValue() + 1);
        Map<String, Integer> stageCounts = (Map<String, Integer>) group.get("stageCounts");
        if (event.getStage() != null) {
            String stage = event.getStage().name();
            stageCounts.put(stage, stageCounts.getOrDefault(stage, 0) + 1);
        }
        ((List<DeviceAnalysisEventView>) group.get("events")).add(view);
        if (event.getStage() == DeviceEventStage.DNS_CNAME || event.getCname() != null) {
            Map<String, Object> cname = new LinkedHashMap<>();
            cname.put("eventSeq", event.getSeq());
            cname.put("ts", event.getTs() != null ? event.getTs().toString() : null);
            cname.put("from", event.getDomain());
            cname.put("to", event.getCname());
            ((List<Map<String, Object>>) group.get("cnameChain")).add(cname);
        }
        if (event.getStage() == DeviceEventStage.DNS_ANSWER || event.getAnswers() != null) {
            Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("eventSeq", event.getSeq());
            answer.put("ts", event.getTs() != null ? event.getTs().toString() : null);
            answer.put("ipVersion", event.getIpVersion());
            answer.put("answers", event.getAnswers());
            answer.put("resolver", event.getResolver());
            ((List<Map<String, Object>>) group.get("answers")).add(answer);
        }
        if (event.getStage() == DeviceEventStage.CONNECT_TCP
                || event.getStage() == DeviceEventStage.TLS_HANDSHAKE
                || event.getStage() == DeviceEventStage.QUIC) {
            Map<String, Object> connection = new LinkedHashMap<>();
            connection.put("eventSeq", event.getSeq());
            connection.put("ts", event.getTs() != null ? event.getTs().toString() : null);
            connection.put("port", event.getPort());
            connection.put("transport", event.getTransport());
            connection.put("stage", event.getStage().name());
            connection.put("decision", event.getDecision());
            ((List<Map<String, Object>>) group.get("connections")).add(connection);
        }
    }

    private String ruleKey(DeviceEvent event) {
        return event.getRule().getType() + "|" + event.getRule().getListId() + "|" + event.getRule().getRuleId();
    }

    Map<String, Object> resolveRule(org.eblocker.server.common.recorder.DeviceEventRule rule) {
        if (rule == null) {
            return null;
        }
        Map<String, Object> resolution = new LinkedHashMap<>();
        resolution.put("type", rule.getType());
        resolution.put("ruleId", rule.getRuleId());
        resolution.put("listId", rule.getListId());
        resolution.put("profileId", rule.getProfileId());
        String resolvedName = null;
        String source = null;
        Boolean listExists = null;
        Boolean listEnabled = null;
        Boolean listLoaded = null;
        Boolean ruleExists = null;
        String ruleVerification = "not_available";
        boolean removed = false;
        String removedKind = null;
        String type = rule.getType() != null ? rule.getType().toLowerCase(Locale.ROOT) : "";
        try {
            if ("pattern".equals(type) && filterManager != null && rule.getListId() != null) {
                FilterStoreConfiguration config = filterManager.getFilterStoreConfigurationById(rule.getListId());
                if (config == null) {
                    // verified absent list descriptor
                    listExists = false;
                    listEnabled = false;
                    listLoaded = false;
                    removed = true;
                    removedKind = "list";
                    source = "filterManager";
                } else {
                    listExists = true;
                    listEnabled = config.isEnabled();
                    resolvedName = config.getName();
                    source = "filterManager";
                    if (!config.isEnabled()) {
                        // disabled lists are kept in configurations but skipped by the cache;
                        // they are disabled, not removed, and their rules are not evaluated
                        listLoaded = false;
                        ruleVerification = "list_disabled";
                    } else {
                        FilterStore store = filterManager.getFilterStore(rule.getListId());
                        listLoaded = store != null;
                        if (store == null) {
                            // enabled but not currently loaded: do not claim removal
                            ruleVerification = "list_not_loaded";
                        } else if (isIndexedPatternCategory(config.getCategory())) {
                            // indexed pattern lists (ADS/TRACKER_BLOCKER/MALWARE) keep only a
                            // compact NetworkFilterIndex + empty meta FilterStore; individual
                            // rule presence is not verifiable from the metadata store
                            ruleExists = null;
                            ruleVerification = "not_verifiable_indexed";
                        } else if (rule.getRuleId() == null) {
                            ruleExists = null;
                            ruleVerification = "no_rule_id";
                        } else {
                            Filter match = store.get(rule.getRuleId());
                            if (match != null) {
                                ruleExists = true;
                                ruleVerification = "verified_present";
                            } else {
                                java.util.Collection<Filter> filters = store.getFilters();
                                if (filters != null && !filters.isEmpty()) {
                                    // verified absence from a loaded non-indexed list store
                                    ruleExists = false;
                                    ruleVerification = "verified_absent";
                                    removed = true;
                                    removedKind = "rule";
                                } else {
                                    ruleExists = null;
                                    ruleVerification = "not_verifiable_empty_store";
                                }
                            }
                        }
                    }
                }
            } else if ("pattern".equals(type) && filterManager == null && rule.getListName() != null) {
                resolvedName = rule.getListName();
                source = "event";
                ruleVerification = "not_available";
            } else if ("pattern".equals(type) && filterManager != null) {
                // no listId recorded: cannot resolve a list descriptor
                resolvedName = rule.getListName();
                source = resolvedName != null ? "event" : null;
                ruleVerification = "no_list_id";
            } else if ("list".equals(type) && domainBlacklistService != null && rule.getListId() != null) {
                DomainFilter<?> filter = domainBlacklistService.getFilter(rule.getListId());
                listLoaded = filter != null;
                if (filter != null) {
                    resolvedName = filter.getName();
                    listExists = true;
                    listEnabled = true;
                    source = "domainBlacklistService";
                    ruleVerification = "not_verifiable";
                } else {
                    listExists = false;
                    listEnabled = false;
                    removed = true;
                    removedKind = "list";
                    source = "domainBlacklistService";
                }
            } else if (rule.getListName() != null) {
                resolvedName = rule.getListName();
                source = "event";
            }
        } catch (RuntimeException e) {
            log.debug("List/rule resolution failed for run event: {}", e.getClass().getSimpleName());
            ruleVerification = "lookup_failed";
            removed = false;
            removedKind = null;
        }
        resolution.put("listName", resolvedName);
        resolution.put("listNameSource", source);
        resolution.put("listExists", listExists);
        resolution.put("listEnabled", listEnabled);
        resolution.put("listLoaded", listLoaded);
        resolution.put("ruleExists", ruleExists);
        resolution.put("ruleVerification", ruleVerification);
        resolution.put("removed", removed);
        if (removed) {
            resolution.put("removedKind", removedKind);
            resolution.put("removedLabelKey", "rule".equals(removedKind) ? KEY_RULE_REMOVED : KEY_LIST_REMOVED);
        }
        return resolution;
    }

    private static boolean isIndexedPatternCategory(org.eblocker.server.icap.filter.Category category) {
        return category == org.eblocker.server.icap.filter.Category.ADS
                || category == org.eblocker.server.icap.filter.Category.TRACKER_BLOCKER
                || category == org.eblocker.server.icap.filter.Category.MALWARE;
    }

    public DeviceAnalysisComparisonResponse getComparison(String runId, String splitMode, int beforeSeconds) {
        int safeBefore = Math.max(MIN_BEFORE_SECONDS, Math.min(MAX_BEFORE_SECONDS, beforeSeconds));
        DiagnosticRun run = loadDeviceAnalysisRun(runId);
        List<DeviceEvent> events = readEvents(run);
        int dropped = droppedFor(run);
        List<DiagnosticRunMarker> markers = runService.markersWithReference(run);
        DeviceAnalysisSummary summary = buildSummary(run, events, dropped, markers);
        DeviceAnalysisComparisonResponse response = new DeviceAnalysisComparisonResponse();
        response.setRunId(run.getId());
        response.setGeneratedAt(clock.instant());
        response.setDropped(dropped);
        response.setSources(summary.getSources());
        response.setCaveatKey(KEY_COMPARISON_DESCRIPTIVE);
        response.setInsufficientDataKey(KEY_COMPARISON_INSUFFICIENT);
        response.setReferenceMarker(summary.getReferenceMarker());
        response.setException(run.getException());

        String mode = splitMode == null ? "auto" : splitMode;
        DeviceAnalysisException exception = run.getException();
        DiagnosticRunMarker referenceMarker = summary.getReferenceMarker();
        Instant now = clock.instant();
        Instant splitAt = null;
        String splitSource = null;
        if (("auto".equals(mode) || "exception".equals(mode)) && exception != null
                && exception.getCreatedAt() != null) {
            splitAt = exception.getCreatedAt();
            splitSource = "exception";
        } else if (("auto".equals(mode) || "marker".equals(mode)) && referenceMarker != null
                && referenceMarker.getAt() != null) {
            splitAt = referenceMarker.getAt();
            splitSource = "marker";
        }
        if (splitAt == null) {
            response.setAvailable(false);
            response.setReason("no_reference");
            response.setReasonKey(KEY_COMPARISON_NO_REFERENCE);
            response.setInsufficientData(true);
            for (DeviceAnalysisSource source : summary.getSources()) {
                if ("missing".equals(source.getStatus())) {
                    response.getMissing().add(missingEntry(source));
                }
            }
            return response;
        }

        Instant runStart = run.getStartedAt();
        if (runStart != null && DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            long preRoll = runService.getPreRollSeconds();
            if (preRoll > 0) {
                runStart = runStart.minusSeconds(preRoll);
            }
        }
        Instant runEnd = run.getFinishedAt();
        if (runEnd == null) {
            runEnd = run.getEndsAt() != null && run.getEndsAt().isBefore(now) ? run.getEndsAt() : now;
        }
        if (runEnd.isAfter(now)) {
            runEnd = now;
        }
        Instant beforeTo = splitAt;
        if (runStart != null && beforeTo.isBefore(runStart)) {
            beforeTo = runStart;
        }
        if (beforeTo.isAfter(runEnd)) {
            beforeTo = runEnd;
        }
        Instant beforeFrom = splitAt.minusSeconds(safeBefore);
        if (runStart != null && beforeFrom.isBefore(runStart)) {
            beforeFrom = runStart;
        }
        if (beforeFrom.isAfter(beforeTo)) {
            beforeFrom = beforeTo;
        }
        Instant duringFrom = splitAt;
        if (runStart != null && duringFrom.isBefore(runStart)) {
            duringFrom = runStart;
        }
        if (duringFrom.isAfter(runEnd)) {
            duringFrom = runEnd;
        }
        Instant duringTo;
        if ("exception".equals(splitSource)) {
            if (exception.getStatus() == DeviceAnalysisExceptionStatus.ACTIVE) {
                duringTo = exception.getEndsAt() != null ? exception.getEndsAt() : now;
            } else if (exception.getEndedAt() != null) {
                duringTo = exception.getEndedAt();
            } else {
                duringTo = exception.getEndsAt() != null ? exception.getEndsAt() : now;
            }
        } else {
            duringTo = splitAt.plusSeconds(safeBefore);
        }
        if (duringTo.isAfter(runEnd)) {
            duringTo = runEnd;
        }
        if (duringTo.isAfter(now)) {
            duringTo = now;
        }
        if (duringTo.isBefore(duringFrom)) {
            duringTo = duringFrom;
        }

        Map<String, Object> split = new LinkedHashMap<>();
        split.put("source", splitSource);
        split.put("at", splitAt.toString());
        split.put("exceptionId", exception != null && "exception".equals(splitSource) ? exception.getId() : null);
        split.put("markerId", referenceMarker != null && "marker".equals(splitSource)
                ? referenceMarker.getId() : null);
        response.setSplit(split);
        response.setBefore(windowMap(beforeFrom, beforeTo));
        response.setDuring(windowMap(duringFrom, duringTo));

        List<DeviceEvent> beforeEvents = inWindow(events, beforeFrom, beforeTo, false);
        List<DeviceEvent> duringEvents = inWindow(events, duringFrom, duringTo, true);
        computeMetrics(response, beforeEvents, duringEvents, summary);
        response.setAvailable(true);
        return response;
    }

    private Map<String, Object> windowMap(Instant from, Instant to) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("from", from != null ? from.toString() : null);
        map.put("to", to != null ? to.toString() : null);
        return map;
    }

    private List<DeviceEvent> inWindow(List<DeviceEvent> events, Instant from, Instant to, boolean inclusiveEnd) {
        List<DeviceEvent> result = new ArrayList<>();
        if (from == null || to == null) {
            return result;
        }
        for (DeviceEvent event : events) {
            Instant ts = event.getTs();
            if (ts == null) {
                continue;
            }
            boolean afterStart = !ts.isBefore(from);
            boolean beforeEnd = inclusiveEnd ? !ts.isAfter(to) : ts.isBefore(to);
            if (afterStart && beforeEnd) {
                result.add(event);
            }
        }
        return result;
    }

    private void computeMetrics(DeviceAnalysisComparisonResponse response,
                                List<DeviceEvent> beforeEvents, List<DeviceEvent> duringEvents,
                                DeviceAnalysisSummary summary) {
        Map<String, Object> metrics = response.getMetrics();
        boolean insufficient = false;

        // Decisions
        Map<String, Object> decisions = new LinkedHashMap<>();
        Map<String, Object> decisionsBefore = decisionCounts(beforeEvents);
        Map<String, Object> decisionsDuring = decisionCounts(duringEvents);
        int decBeforeSamples = ((Number) decisionsBefore.get("total")).intValue();
        int decDuringSamples = ((Number) decisionsDuring.get("total")).intValue();
        boolean decInsufficient = decBeforeSamples < MIN_SAMPLES || decDuringSamples < MIN_SAMPLES;
        decisions.put("before", decisionsBefore);
        decisions.put("during", decisionsDuring);
        decisions.put("delta", deltaMap(decisionsBefore, decisionsDuring));
        decisions.put("insufficientData", decInsufficient);
        decisions.put("status", decInsufficient ? "insufficient_data" : "measured");
        metrics.put("decisions", decisions);
        insufficient |= decInsufficient;

        // DNS answers / IPv4 / IPv6
        Map<String, Object> dns = new LinkedHashMap<>();
        Map<String, Object> dnsBefore = dnsAnswerStats(beforeEvents);
        Map<String, Object> dnsDuring = dnsAnswerStats(duringEvents);
        int dnsBeforeSamples = ((Number) dnsBefore.get("samples")).intValue();
        int dnsDuringSamples = ((Number) dnsDuring.get("samples")).intValue();
        boolean dnsInsufficient = dnsBeforeSamples < MIN_SAMPLES || dnsDuringSamples < MIN_SAMPLES;
        dns.put("before", dnsBefore);
        dns.put("during", dnsDuring);
        dns.put("delta", deltaMap(dnsBefore, dnsDuring));
        dns.put("insufficientData", dnsInsufficient);
        dns.put("status", dnsInsufficient ? "insufficient_data" : "measured");
        metrics.put("dnsAnswers", dns);
        insufficient |= dnsInsufficient;

        Map<String, Object> ipv4 = ipVersionMetric(beforeEvents, duringEvents, 4);
        metrics.put("ipv4", ipv4);
        insufficient |= Boolean.TRUE.equals(ipv4.get("insufficientData"));
        Map<String, Object> ipv6 = ipVersionMetric(beforeEvents, duringEvents, 6);
        metrics.put("ipv6", ipv6);
        insufficient |= Boolean.TRUE.equals(ipv6.get("insufficientData"));

        // TCP connections
        Map<String, Object> tcp = new LinkedHashMap<>();
        int tcpBefore = countStage(beforeEvents, DeviceEventStage.CONNECT_TCP);
        int tcpDuring = countStage(duringEvents, DeviceEventStage.CONNECT_TCP);
        boolean tcpInsufficient = tcpBefore < MIN_SAMPLES || tcpDuring < MIN_SAMPLES;
        tcp.put("before", countMap("connections", tcpBefore));
        tcp.put("during", countMap("connections", tcpDuring));
        tcp.put("delta", singletonDelta("connections", tcpBefore, tcpDuring));
        tcp.put("insufficientData", tcpInsufficient);
        tcp.put("status", tcpInsufficient ? "insufficient_data" : "measured");
        metrics.put("tcp", tcp);
        insufficient |= tcpInsufficient;

        // TLS / QUIC outcomes (P4.2 local sinks; missing only when not registered and no events)
        Set<DeviceEventStage> instrumented = eventRecorder != null
                ? eventRecorder.getInstrumentedStages() : Collections.emptySet();
        boolean tlsInstrumented = instrumented.contains(DeviceEventStage.TLS_HANDSHAKE)
                || stageCount(summary, "TLS_HANDSHAKE") > 0;
        boolean quicInstrumented = instrumented.contains(DeviceEventStage.QUIC)
                || stageCount(summary, "QUIC") > 0;
        Map<String, Object> tls = stageMetric(beforeEvents, duringEvents, DeviceEventStage.TLS_HANDSHAKE,
                "handshakes", tlsInstrumented);
        metrics.put("tls", tls);
        insufficient |= Boolean.TRUE.equals(tls.get("insufficientData"));
        Map<String, Object> quic = stageMetric(beforeEvents, duringEvents, DeviceEventStage.QUIC,
                "connections", quicInstrumented);
        metrics.put("quic", quic);
        insufficient |= Boolean.TRUE.equals(quic.get("insufficientData"));

        // Aborts
        Map<String, Object> aborts = new LinkedHashMap<>();
        Map<String, Object> abortsBefore = abortCounts(beforeEvents);
        Map<String, Object> abortsDuring = abortCounts(duringEvents);
        int abortBeforeSamples = ((Number) abortsBefore.get("total")).intValue();
        int abortDuringSamples = ((Number) abortsDuring.get("total")).intValue();
        boolean abortInsufficient = abortBeforeSamples < MIN_SAMPLES || abortDuringSamples < MIN_SAMPLES;
        aborts.put("before", abortsBefore);
        aborts.put("during", abortsDuring);
        aborts.put("delta", singletonDelta("total", abortBeforeSamples, abortDuringSamples));
        aborts.put("insufficientData", abortInsufficient);
        aborts.put("status", abortInsufficient ? "insufficient_data" : "measured");
        metrics.put("aborts", aborts);
        insufficient |= abortInsufficient;

        // Latency
        Map<String, Object> latency = new LinkedHashMap<>();
        Map<String, Object> latencyBefore = latencyStats(beforeEvents);
        Map<String, Object> latencyDuring = latencyStats(duringEvents);
        int latBeforeSamples = ((Number) latencyBefore.get("samples")).intValue();
        int latDuringSamples = ((Number) latencyDuring.get("samples")).intValue();
        boolean latInsufficient = latBeforeSamples < MIN_SAMPLES || latDuringSamples < MIN_SAMPLES;
        latency.put("before", latencyBefore);
        latency.put("during", latencyDuring);
        latency.put("delta", latencyDelta(latencyBefore, latencyDuring));
        latency.put("insufficientData", latInsufficient);
        latency.put("status", latInsufficient ? "insufficient_data" : "measured");
        metrics.put("latency", latency);
        insufficient |= latInsufficient;

        response.setInsufficientData(insufficient);
        for (DeviceAnalysisSource source : summary.getSources()) {
            if ("missing".equals(source.getStatus())) {
                response.getMissing().add(missingEntry(source));
            }
        }
    }

    private Map<String, Object> missingEntry(DeviceAnalysisSource source) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("stage", source.getStage() != null ? source.getStage().name() : null);
        entry.put("status", "missing");
        entry.put("reason", source.getReason());
        entry.put("textKey", "adminconsole.diagnostics.deviceAnalysis.noMeasurement");
        return entry;
    }

    private static int stageCount(DeviceAnalysisSummary summary, String stage) {
        if (summary == null || summary.getCountsByStage() == null) {
            return 0;
        }
        Integer count = summary.getCountsByStage().get(stage);
        return count != null ? count : 0;
    }

    private Map<String, Object> stageMetric(List<DeviceEvent> beforeEvents, List<DeviceEvent> duringEvents,
                                            DeviceEventStage stage, String countKey, boolean instrumented) {
        if (!instrumented) {
            return missingMetric("not_instrumented");
        }
        int before = countStage(beforeEvents, stage);
        int during = countStage(duringEvents, stage);
        boolean insufficientData = before < MIN_SAMPLES || during < MIN_SAMPLES;
        Map<String, Object> metric = new LinkedHashMap<>();
        metric.put("before", countMap(countKey, before));
        metric.put("during", countMap(countKey, during));
        metric.put("delta", singletonDelta(countKey, before, during));
        metric.put("insufficientData", insufficientData);
        metric.put("status", insufficientData ? "insufficient_data" : "measured");
        return metric;
    }

    private Map<String, Object> missingMetric(String reason) {
        Map<String, Object> metric = new LinkedHashMap<>();
        metric.put("status", "missing");
        metric.put("reason", reason);
        metric.put("textKey", "adminconsole.diagnostics.deviceAnalysis.noMeasurement");
        return metric;
    }

    private Map<String, Object> decisionCounts(List<DeviceEvent> events) {
        int total = 0;
        int blocked = 0;
        int allowed = 0;
        for (DeviceEvent event : events) {
            if (event.getStage() != DeviceEventStage.FILTER_DECISION) {
                continue;
            }
            total++;
            if ("blocked".equals(event.getDecision())) {
                blocked++;
            } else if ("allowed".equals(event.getDecision())) {
                allowed++;
            }
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("total", total);
        map.put("blocked", blocked);
        map.put("allowed", allowed);
        return map;
    }

    private Map<String, Object> deltaMap(Map<String, Object> before, Map<String, Object> during) {
        Map<String, Object> delta = new LinkedHashMap<>();
        for (String key : before.keySet()) {
            Object b = before.get(key);
            Object d = during.get(key);
            if (b instanceof Number && d instanceof Number) {
                delta.put(key, ((Number) d).longValue() - ((Number) b).longValue());
            }
        }
        return delta;
    }

    private Map<String, Object> singletonDelta(String key, int before, int during) {
        Map<String, Object> delta = new LinkedHashMap<>();
        delta.put(key, during - before);
        return delta;
    }

    private Map<String, Object> countMap(String key, int value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(key, value);
        return map;
    }

    private Map<String, Object> dnsAnswerStats(List<DeviceEvent> events) {
        int eventsWithAnswers = 0;
        int answers = 0;
        int ipv4 = 0;
        int ipv6 = 0;
        for (DeviceEvent event : events) {
            if (event.getStage() != DeviceEventStage.DNS_ANSWER && event.getAnswers() == null) {
                continue;
            }
            eventsWithAnswers++;
            if (event.getAnswers() != null) {
                for (String answer : event.getAnswers()) {
                    answers++;
                    if (answer != null && answer.contains(":")) {
                        ipv6++;
                    } else {
                        ipv4++;
                    }
                }
            }
        }
        int samples = Math.max(eventsWithAnswers, answers);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("samples", samples);
        map.put("events", eventsWithAnswers);
        map.put("answers", answers);
        map.put("ipv4", ipv4);
        map.put("ipv6", ipv6);
        return map;
    }

    private Map<String, Object> ipVersionMetric(List<DeviceEvent> beforeEvents, List<DeviceEvent> duringEvents,
                                                int version) {
        Map<String, Object> before = dnsAnswerStats(beforeEvents);
        Map<String, Object> during = dnsAnswerStats(duringEvents);
        int b = ((Number) (version == 4 ? before.get("ipv4") : before.get("ipv6"))).intValue();
        int d = ((Number) (version == 4 ? during.get("ipv4") : during.get("ipv6"))).intValue();
        int samplesBefore = ((Number) before.get("samples")).intValue();
        int samplesDuring = ((Number) during.get("samples")).intValue();
        boolean insufficient = samplesBefore < MIN_SAMPLES || samplesDuring < MIN_SAMPLES;
        Map<String, Object> metric = new LinkedHashMap<>();
        Map<String, Object> bm = new LinkedHashMap<>();
        bm.put("answers", b);
        Map<String, Object> dm = new LinkedHashMap<>();
        dm.put("answers", d);
        metric.put("before", bm);
        metric.put("during", dm);
        metric.put("delta", singletonDelta("answers", b, d));
        metric.put("insufficientData", insufficient);
        metric.put("status", insufficient ? "insufficient_data" : "measured");
        return metric;
    }

    private int countStage(List<DeviceEvent> events, DeviceEventStage stage) {
        int count = 0;
        for (DeviceEvent event : events) {
            if (event.getStage() == stage) {
                count++;
            }
        }
        return count;
    }

    private Map<String, Object> abortCounts(List<DeviceEvent> events) {
        int total = 0;
        Map<String, Object> byReason = new LinkedHashMap<>();
        for (DeviceEvent event : events) {
            if (event.getStage() != DeviceEventStage.ABORT) {
                continue;
            }
            total++;
            String reason = event.getDecision() != null ? event.getDecision() : "unknown";
            byReason.put(reason, ((Integer) byReason.getOrDefault(reason, 0)) + 1);
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("total", total);
        map.put("byReason", byReason);
        return map;
    }

    private Map<String, Object> latencyStats(List<DeviceEvent> events) {
        int samples = 0;
        long sum = 0;
        long min = Long.MAX_VALUE;
        long max = 0;
        for (DeviceEvent event : events) {
            if (event.getLatencyMs() == null) {
                continue;
            }
            long value = event.getLatencyMs();
            samples++;
            sum += value;
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("samples", samples);
        map.put("minMs", samples > 0 ? min : null);
        map.put("maxMs", samples > 0 ? max : null);
        map.put("avgMs", samples > 0 ? (double) sum / samples : null);
        return map;
    }

    private Map<String, Object> latencyDelta(Map<String, Object> before, Map<String, Object> during) {
        Map<String, Object> delta = new LinkedHashMap<>();
        Object b = before.get("avgMs");
        Object d = during.get("avgMs");
        if (b instanceof Number && d instanceof Number) {
            delta.put("avgMs", ((Number) d).doubleValue() - ((Number) b).doubleValue());
        }
        Integer bs = (Integer) before.get("samples");
        Integer ds = (Integer) during.get("samples");
        delta.put("samples", (ds != null ? ds : 0) - (bs != null ? bs : 0));
        return delta;
    }

    private DeviceAnalysisSummary buildSummary(DiagnosticRun run, List<DeviceEvent> events,
                                               int dropped, List<DiagnosticRunMarker> markers) {
        DeviceAnalysisSummary summary = new DeviceAnalysisSummary();
        summary.setRunId(run.getId());
        summary.setState(run.getState() != null ? run.getState().name() : null);
        summary.setDeviceId(run.getDeviceId());
        summary.setEventCount(events.size());
        summary.setDropped(dropped);
        Map<String, Integer> counts = new LinkedHashMap<>();
        Set<DeviceEventStage> present = EnumSet.noneOf(DeviceEventStage.class);
        for (DeviceEventStage stage : DeviceEventRecorder.EXPECTED_STAGES) {
            counts.put(stage.name(), 0);
        }
        for (DeviceEvent event : events) {
            if (event.getStage() != null) {
                present.add(event.getStage());
                counts.put(event.getStage().name(), counts.getOrDefault(event.getStage().name(), 0) + 1);
            }
        }
        summary.setCountsByStage(counts);
        List<DeviceEventStageAvailability> availability = DeviceEventRecorder.availabilityFor(dropped, present,
                eventRecorder.getInstrumentedStages());
        summary.setAvailability(availability);
        List<DeviceAnalysisSource> sources = buildSources(availability, counts, run);
        summary.setSources(sources);
        summary.setMarkers(markers);
        DiagnosticRunMarker reference = null;
        for (DiagnosticRunMarker marker : markers) {
            if (Boolean.TRUE.equals(marker.getReference())) {
                reference = marker;
                break;
            }
        }
        if (reference == null && !markers.isEmpty()) {
            reference = markers.get(0);
        }
        summary.setReferenceMarker(reference);
        summary.setReferenceMarkerId(reference != null ? reference.getId() : null);
        summary.setException(run.getException());
        summary.setNoMeasurement(events.isEmpty() && dropped == 0);
        summary.setNoMeasurementKey(events.isEmpty() && dropped == 0 ? KEY_NO_MEASUREMENT : null);
        DeviceEventRecorder.PreRollStats preRollStats = eventRecorder != null
                ? eventRecorder.getPreRollStats(run.getId())
                : new DeviceEventRecorder.PreRollStats(0, 0);
        summary.setPreRollSupported(true);
        summary.setPreRollReason(null);
        summary.setPreRollSeconds(runService.getPreRollSeconds());
        summary.setPreRollMaxEvents(preRollMaxEvents);
        summary.setPreRollEventCount(preRollStats.getEvents());
        summary.setPreRollDropped(preRollStats.getDropped());
        summary.setGeneratedAt(clock.instant());
        summary.setExpiresAt(run.getExpiresAt());

        if (reference != null && reference.getAt() != null) {
            Instant refAt = reference.getAt();
            Map<String, Object> firstError = null;
            Map<String, Object> firstBlock = null;
            Map<String, Object> firstIssue = null;
            List<DeviceEvent> sorted = new ArrayList<>(events);
            sorted.sort((a, b) -> {
                int cmp = compareInstants(a.getTs(), b.getTs());
                if (cmp != 0) {
                    return cmp;
                }
                return Long.compare(a.getSeq(), b.getSeq());
            });
            for (DeviceEvent event : sorted) {
                if (event.getStage() == DeviceEventStage.PLAYBACK_MARKER || event.getTs() == null) {
                    continue;
                }
                if (event.getTs().isBefore(refAt)) {
                    continue;
                }
                boolean error = event.getStage() == DeviceEventStage.ABORT
                        || isErrorDecision(event.getDecision());
                boolean block = event.getStage() == DeviceEventStage.FILTER_DECISION
                        && "blocked".equals(event.getDecision());
                Map<String, Object> eventMap = issueEventMap(event);
                if (error && firstError == null) {
                    firstError = eventMap;
                }
                if (block && firstBlock == null) {
                    firstBlock = eventMap;
                }
                if ((error || block) && firstIssue == null) {
                    firstIssue = eventMap;
                }
                if (firstError != null && firstBlock != null && firstIssue != null) {
                    break;
                }
            }
            summary.setFirstErrorAfterMarker(firstError);
            summary.setFirstBlockAfterMarker(firstBlock);
            summary.setFirstIssueAfterMarker(firstIssue);
        }
        return summary;
    }

    private List<DeviceAnalysisSource> buildSources(List<DeviceEventStageAvailability> availability,
                                                    Map<String, Integer> counts, DiagnosticRun run) {
        List<DeviceAnalysisSource> sources = new ArrayList<>();
        boolean torRouted = isDeviceTorRouted(run != null ? run.getDeviceId() : null);
        for (DeviceEventStageAvailability entry : availability) {
            DeviceEventStage stage = entry.getStage();
            DeviceEventAvailability avail = entry.getAvailability();
            if (stage == DeviceEventStage.TOR && avail != DeviceEventAvailability.MEASURED) {
                if (!torRouted) {
                    sources.add(new DeviceAnalysisSource(stage, "missing", "device_not_routed", avail, null));
                } else if (avail == DeviceEventAvailability.NO_DATA) {
                    // TOR is instrumented by the P3 Tor-Doktor probe hook; no summary event in this run
                    sources.add(new DeviceAnalysisSource(stage, "missing", "no_data", avail, null));
                } else {
                    sources.add(new DeviceAnalysisSource(stage, "missing", "not_instrumented", avail, null));
                }
            } else if (avail == DeviceEventAvailability.MEASURED) {
                sources.add(new DeviceAnalysisSource(stage, "measured", null, avail,
                        counts.getOrDefault(stage.name(), 0)));
            } else if (avail == DeviceEventAvailability.NOT_INSTRUMENTED) {
                sources.add(new DeviceAnalysisSource(stage, "missing", "not_instrumented", avail, null));
            } else if (avail == DeviceEventAvailability.DROPPED) {
                sources.add(new DeviceAnalysisSource(stage, "missing", "dropped", avail, entry.getCount()));
            } else {
                String reason = avail != null ? avail.getValue() : "no_data";
                if ("no_data".equals(reason)) {
                    sources.add(new DeviceAnalysisSource(stage, "missing", "no_data", avail, null));
                } else {
                    sources.add(new DeviceAnalysisSource(stage, "missing", reason, avail, null));
                }
            }
        }
        return sources;
    }

    private boolean isDeviceTorRouted(String deviceId) {
        if (deviceService == null || deviceId == null) {
            return false;
        }
        try {
            Device device = deviceService.getDeviceById(deviceId);
            return device != null && device.isEnabled() && device.isUseAnonymizationService()
                    && device.isRoutedThroughTor();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean isErrorDecision(String decision) {
        if (decision == null) {
            return false;
        }
        String d = decision.toLowerCase(Locale.ROOT);
        return d.contains("error") || "timeout".equals(d) || "exception".equals(d) || "failed".equals(d);
    }

    private static int compareInstants(Instant a, Instant b) {
        if (a == null && b == null) {
            return 0;
        }
        if (a == null) {
            return 1;
        }
        if (b == null) {
            return -1;
        }
        return a.compareTo(b);
    }

    private Map<String, Object> issueEventMap(DeviceEvent event) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("seq", event.getSeq());
        map.put("ts", event.getTs() != null ? event.getTs().toString() : null);
        map.put("stage", event.getStage() != null ? event.getStage().name() : null);
        map.put("domain", event.getDomain());
        map.put("decision", event.getDecision());
        map.put("source", event.getSource());
        return map;
    }

    // ---------------------------------------------------------------------
    // Bounded temporary exception lifecycle
    // ---------------------------------------------------------------------

    public DeviceAnalysisExceptionResponse getException(String runId) {
        DiagnosticRun run = loadDeviceAnalysisRun(runId);
        return new DeviceAnalysisExceptionResponse(run, run.getException(), deviceName(run.getDeviceId()));
    }

    public DeviceAnalysisExceptionResponse createException(String runId, DeviceAnalysisExceptionRequest request,
                                                           DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        if (request == null || request.getTarget() == null || request.getTarget().trim().isEmpty()) {
            throw new BadRequestException(ERROR_INVALID_EXCEPTION);
        }
        String target = validateTarget(request.getTarget());
        long duration = request.getDurationSeconds() <= 0 ? DEFAULT_EXCEPTION_DURATION_SECONDS
                : request.getDurationSeconds();
        if (!ALLOWED_EXCEPTION_DURATIONS.contains(duration) || duration > MAX_EXCEPTION_DURATION_SECONDS) {
            throw new BadRequestException(ERROR_INVALID_EXCEPTION);
        }
        DeviceAnalysisException created = runService.withRunLocked(runId, (run, now, save) -> {
            if (!DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                throw new BadRequestException(ERROR_INVALID_TOOL);
            }
            if (run.getState() == null || !run.getState().isActive()) {
                throw new ConflictException(ERROR_INVALID_STATE);
            }
            if (run.getException() != null) {
                if (run.getException().isActive()) {
                    throw new ConflictException(ERROR_CONFLICT_EXCEPTION);
                }
                throw new ConflictException(ERROR_EXCEPTION_LIMIT);
            }
            List<DeviceEvent> events = eventRecorder != null
                    ? eventRecorder.listAllEvents(run) : Collections.emptyList();
            DeviceEvent blockedEvent = null;
            for (DeviceEvent event : events) {
                if (event.getSeq() == request.getEventSeq()) {
                    blockedEvent = event;
                    break;
                }
            }
            if (blockedEvent == null || !isBlockedEvent(blockedEvent)
                    || !target.equals(blockedEvent.getDomain())
                    || (blockedEvent.getDeviceId() != null && run.getDeviceId() != null
                    && !run.getDeviceId().equals(blockedEvent.getDeviceId()))) {
                throw new BadRequestException(ERROR_INVALID_EXCEPTION);
            }
            Instant endsAt = now.plusSeconds(duration);
            if (run.getEndsAt() != null && endsAt.isAfter(run.getEndsAt())) {
                endsAt = run.getEndsAt();
            }
            if (!endsAt.isAfter(now)) {
                throw new ConflictException(ERROR_INVALID_STATE);
            }
            DeviceAnalysisException exception = new DeviceAnalysisException();
            exception.setId(newExceptionId());
            exception.setRunId(run.getId());
            exception.setDeviceId(run.getDeviceId());
            exception.setTarget(target);
            exception.setEventSeq(request.getEventSeq());
            exception.setCreatedAt(now);
            exception.setRequestedDurationSeconds(duration);
            exception.setDurationSeconds(Math.max(1L, Duration.between(now, endsAt).getSeconds()));
            exception.setEndsAt(endsAt);
            exception.setStatus(DeviceAnalysisExceptionStatus.ACTIVE);
            if (temporaryExceptionService != null && !temporaryExceptionService.activate(exception)) {
                throw new ConflictException(ERROR_CONFLICT_EXCEPTION);
            }
            run.setException(exception);
            try {
                if (eventRecorder != null) {
                    eventRecorder.recordExceptionEvent(run, target, "exception_created");
                }
                auditLog.exceptionCreated(run, auditActor);
                runService.recordAudit("EXCEPTION", run, auditActor);
                save.run();
            } catch (RuntimeException e) {
                if (temporaryExceptionService != null) {
                    temporaryExceptionService.deactivate(exception.getId());
                }
                throw e;
            }
            return exception;
        });
        DiagnosticRun refreshed = runService.getRun(runId);
        return new DeviceAnalysisExceptionResponse(refreshed, refreshed.getException() != null
                ? refreshed.getException() : created, deviceName(refreshed.getDeviceId()));
    }

    public DeviceAnalysisExceptionResponse endException(String runId, String exceptionId,
                                                        DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        if (exceptionId == null || exceptionId.trim().isEmpty()) {
            throw new NotFoundException(ERROR_NOT_FOUND);
        }
        String normalizedId = exceptionId.trim();
        runService.withRunLocked(runId, (run, now, save) -> {
            if (!DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                throw new BadRequestException(ERROR_INVALID_TOOL);
            }
            DeviceAnalysisException exception = run.getException();
            if (exception == null || !normalizedId.equals(exception.getId())) {
                throw new NotFoundException(ERROR_NOT_FOUND);
            }
            if (!exception.isActive()) {
                return null;
            }
            endExceptionLocked(run, exception, DeviceAnalysisExceptionStatus.ENDED, "manual", now,
                    auditLog, "EXCEPTION_END", auditActor);
            save.run();
            return null;
        });
        DiagnosticRun refreshed = runService.getRun(runId);
        return new DeviceAnalysisExceptionResponse(refreshed, refreshed.getException(),
                deviceName(refreshed.getDeviceId()));
    }

    public DeviceAnalysisExceptionResponse endExceptionByExceptionId(String exceptionId,
                                                                   DiagnosticActor actor) {
        if (exceptionId == null || exceptionId.trim().isEmpty()) {
            throw new NotFoundException(ERROR_NOT_FOUND);
        }
        String normalizedId = exceptionId.trim();
        for (DiagnosticRun candidate : store.findAll()) {
            if (candidate.getException() != null && normalizedId.equals(candidate.getException().getId())) {
                return endException(candidate.getId(), normalizedId, actor);
            }
        }
        throw new NotFoundException(ERROR_NOT_FOUND);
    }

    private void endExceptionLocked(DiagnosticRun run, DeviceAnalysisException exception,
                                    DeviceAnalysisExceptionStatus status, String reason, Instant now,
                                    DiagnosticRunAuditLog log, String auditAction, DiagnosticActor actor) {
        exception.setStatus(status);
        exception.setEndReason(reason);
        Instant endedAt = now;
        if (status == DeviceAnalysisExceptionStatus.EXPIRED && exception.getEndsAt() != null
                && exception.getEndsAt().isBefore(now)) {
            endedAt = exception.getEndsAt();
        }
        exception.setEndedAt(endedAt);
        if (temporaryExceptionService != null) {
            temporaryExceptionService.deactivate(exception.getId());
        }
        if (eventRecorder != null && run.getDeviceId() != null) {
            eventRecorder.recordExceptionEvent(run, exception.getTarget(),
                    status == DeviceAnalysisExceptionStatus.EXPIRED ? "exception_expired" : "exception_ended");
        }
        if (log != null) {
            if (status == DeviceAnalysisExceptionStatus.EXPIRED) {
                log.exceptionExpired(run, actor);
            } else {
                log.exceptionEnded(run, actor);
            }
        }
        runService.recordAudit(auditAction, run, actor);
    }

    private String validateTarget(String raw) {
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > 253) {
            throw new BadRequestException(ERROR_INVALID_EXCEPTION);
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x20 || c == '/' || c == '?' || c == '#' || c == '@' || c == '\\' || c == '*') {
                throw new BadRequestException(ERROR_INVALID_EXCEPTION);
            }
        }
        String normalized = DeviceEventSanitizer.normalizeDomain(trimmed);
        if (normalized == null) {
            throw new BadRequestException(ERROR_INVALID_EXCEPTION);
        }
        return normalized;
    }

    private boolean isBlockedEvent(DeviceEvent event) {
        if (event == null) {
            return false;
        }
        if (event.getStage() == DeviceEventStage.FILTER_DECISION) {
            return "blocked".equals(event.getDecision());
        }
        if (event.getStage() == DeviceEventStage.ABORT) {
            return event.getDecision() != null && !"allowed".equals(event.getDecision());
        }
        return false;
    }

    private String newExceptionId() {
        byte[] bytes = new byte[8];
        secureRandom.nextBytes(bytes);
        return "exc-" + HexFormat.of().formatHex(bytes);
    }

    private String deviceName(String deviceId) {
        if (deviceService == null || deviceId == null) {
            return null;
        }
        try {
            Device device = deviceService.getDeviceById(deviceId);
            return device != null ? device.getName() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------------
    // JSON export
    // ---------------------------------------------------------------------

    public ExportPayload export(String runId) {
        DiagnosticRun run = loadDeviceAnalysisRun(runId);
        List<DeviceEvent> events = readEvents(run);
        int dropped = droppedFor(run);
        List<DiagnosticRunMarker> markers = runService.markersWithReference(run);
        DeviceAnalysisSummary summary = buildSummary(run, events, dropped, markers);
        Map<String, Map<String, Object>> ruleCache = new HashMap<>();
        List<DeviceAnalysisEventView> views = new ArrayList<>(events.size());
        for (DeviceEvent event : events) {
            views.add(new DeviceAnalysisEventView(event,
                    event.getRule() != null ? ruleCache.computeIfAbsent(ruleKey(event), k -> resolveRule(event.getRule())) : null));
        }
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("format", "eblocker-device-analysis");
        base.put("version", 1);
        base.put("exportedAt", clock.instant().toString());
        base.put("noteKey", KEY_EXPORT_NOT_IN_REPORT);
        base.put("run", run);
        base.put("summary", summary);
        base.put("markers", markers);
        base.put("exception", run.getException());
        base.put("dropped", dropped);
        base.put("totalEventCount", views.size());
        base.put("truncated", false);
        base.put("events", Collections.emptyList());
        long exportLimit = MAX_EXPORT_BYTES;
        if (eventRecorder != null && eventRecorder.getMaxEventBytes() > 0) {
            exportLimit = Math.min(MAX_EXPORT_BYTES, eventRecorder.getMaxEventBytes());
        }
        byte[] baseBytes = serialize(base);
        int included = 0;
        byte[] best = baseBytes;
        if (baseBytes.length <= exportLimit && !views.isEmpty()) {
            int lo = 0;
            int hi = views.size();
            while (lo < hi) {
                int mid = (lo + hi + 1) / 2;
                Map<String, Object> doc = new LinkedHashMap<>(base);
                doc.put("events", views.subList(0, mid));
                doc.put("includedEventCount", mid);
                doc.put("truncated", mid < views.size());
                byte[] candidate = serialize(doc);
                if (candidate.length <= exportLimit) {
                    lo = mid;
                    best = candidate;
                    included = mid;
                } else {
                    hi = mid - 1;
                }
            }
        }
        if (included == 0) {
            Map<String, Object> doc = new LinkedHashMap<>(base);
            doc.put("includedEventCount", 0);
            doc.put("truncated", !views.isEmpty());
            best = serialize(doc);
        }
        boolean truncated = included < views.size();
        return new ExportPayload(best, "device-analysis-" + run.getId() + ".json", included, views.size(), truncated);
    }

    private byte[] serialize(Object value) {
        try {
            return objectMapper.writeValueAsBytes(value);
        } catch (Exception e) {
            throw new IllegalStateException("Could not serialize device analysis export", e);
        }
    }

    public static final class ExportPayload {
        private final byte[] body;
        private final String filename;
        private final int includedEventCount;
        private final int totalEventCount;
        private final boolean truncated;

        public ExportPayload(byte[] body, String filename, int includedEventCount,
                             int totalEventCount, boolean truncated) {
            this.body = body;
            this.filename = filename;
            this.includedEventCount = includedEventCount;
            this.totalEventCount = totalEventCount;
            this.truncated = truncated;
        }

        public byte[] getBody() { return body; }
        public String getFilename() { return filename; }
        public int getIncludedEventCount() { return includedEventCount; }
        public int getTotalEventCount() { return totalEventCount; }
        public boolean isTruncated() { return truncated; }
    }

    // ---------------------------------------------------------------------
    // Two-phase tool preparation (called with the run service lock held):
    // async capture-arming handoff, typically milliseconds in production;
    // tests/runners can hold it to exercise pre-roll capture deterministically.
    // ---------------------------------------------------------------------

    @Override
    public void onPrepare(DiagnosticRun run, Map<String, Object> params, PreparationControl preparation) {
        if (run == null || run.getId() == null || preparation == null) {
            return;
        }
        final String runId = run.getId();
        final String deviceId = run.getDeviceId();
        Runnable task = () -> {
            try {
                if (eventRecorder == null || eventRecorder.isPreparingRun(runId, deviceId)) {
                    preparation.complete();
                } else {
                    preparation.fail(DiagnosticRunService.ERROR_FAILED);
                }
            } catch (RuntimeException e) {
                log.warn("Device analysis preparation failed for run {} ({})", runId,
                        e.getClass().getSimpleName());
                preparation.fail(DiagnosticRunService.ERROR_FAILED);
            }
        };
        if (preparationExecutor == null) {
            task.run();
            return;
        }
        try {
            preparationExecutor.execute(task);
        } catch (RuntimeException e) {
            log.warn("Device analysis preparation could not be scheduled for run {} ({})", runId,
                    e.getClass().getSimpleName());
            preparation.fail(DiagnosticRunService.ERROR_FAILED);
        }
    }

    // ---------------------------------------------------------------------
    // Lifecycle hooks (called with the run service lock held)
    // ---------------------------------------------------------------------

    @Override
    public void onRunAccess(DiagnosticRun run, Instant now) {
        if (run == null || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            return;
        }
        DeviceAnalysisException exception = run.getException();
        if (exception != null && exception.isActive() && exception.getEndsAt() != null
                && !now.isBefore(exception.getEndsAt())) {
            endExceptionLocked(run, exception, DeviceAnalysisExceptionStatus.EXPIRED, "expired",
                    exception.getEndsAt(), auditLog, "EXCEPTION_EXPIRE", DiagnosticActor.system());
            store.save(run);
        }
    }

    @Override
    public void onRunFinishing(DiagnosticRun run, DiagnosticRunState state, Instant now) {
        if (run == null || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            return;
        }
        DeviceAnalysisException exception = run.getException();
        if (exception != null && exception.isActive()) {
            boolean timerDue = exception.getEndsAt() != null && !now.isBefore(exception.getEndsAt());
            if (timerDue) {
                endExceptionLocked(run, exception, DeviceAnalysisExceptionStatus.EXPIRED, "expired",
                        exception.getEndsAt(), auditLog, "EXCEPTION_EXPIRE", DiagnosticActor.system());
            } else {
                endExceptionLocked(run, exception, DeviceAnalysisExceptionStatus.ENDED,
                        endReasonForRunState(state), now, auditLog, "EXCEPTION_END", DiagnosticActor.system());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("kind", "deviceAnalysis");
        DiagnosticRunProgress progress = eventRecorder != null ? eventRecorder.getProgress(run.getId()) : null;
        boolean started = run.getStartedAt() != null;
        result.put("eventCount", started
                ? (progress != null ? progress.getEvents() : run.getProgress() != null
                ? run.getProgress().getEvents() : 0)
                : 0);
        result.put("dropped", progress != null ? progress.getDropped() : run.getProgress() != null
                ? run.getProgress().getDropped() : 0);
        result.put("markerCount", store != null && run.getId() != null ? store.markerCount(run.getId()) : 0);
        DeviceEventRecorder.PreRollStats preRollStats = eventRecorder != null
                ? eventRecorder.getPreRollStats(run.getId())
                : new DeviceEventRecorder.PreRollStats(0, 0);
        result.put("preRollSupported", true);
        result.put("preRollReason", null);
        result.put("preRollSeconds", runService.getPreRollSeconds());
        result.put("preRollMaxEvents", preRollMaxEvents);
        result.put("preRollEventCount", started ? preRollStats.getEvents() : 0);
        result.put("preRollDropped", preRollStats.getDropped());
        result.put("exceptionActive", false);
        run.setResult(mergeResult(run.getResult(), result));
        run.setResultAvailable(true);
    }

    private Map<String, Object> mergeResult(Map<String, Object> existing, Map<String, Object> add) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (existing != null) {
            merged.putAll(existing);
        }
        merged.putAll(add);
        return merged;
    }

    private String endReasonForRunState(DiagnosticRunState state) {
        if (state == null) {
            return "run_end";
        }
        switch (state) {
            case CANCELLED:
                return "run_cancel";
            case EXPIRED:
                return "run_expire";
            case FAILED:
                return "run_failed";
            case INTERRUPTED:
                return "restart";
            case COMPLETED:
            default:
                return "run_end";
        }
    }

    @Override
    public void onRunRemoved(String runId) {
        if (temporaryExceptionService != null) {
            temporaryExceptionService.deactivateByRun(runId);
        }
    }

    @Override
    public void onAllCleared() {
        if (temporaryExceptionService != null) {
            temporaryExceptionService.clearAll();
        }
    }

    @Override
    public void onMaintenance(Instant now) {
        if (temporaryExceptionService == null || store == null) {
            return;
        }
        List<TemporaryExceptionService.ActiveException> due = temporaryExceptionService.expireDue(now);
        Set<String> handled = new java.util.HashSet<>();
        for (TemporaryExceptionService.ActiveException active : due) {
            handled.add(active.getRunId());
            expireForRun(active.getRunId(), active.getExceptionId(), now);
        }
        for (DiagnosticRun run : store.findAll()) {
            if (!DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool()) || handled.contains(run.getId())) {
                continue;
            }
            DeviceAnalysisException exception = run.getException();
            if (exception != null && exception.isActive() && exception.getEndsAt() != null
                    && !now.isBefore(exception.getEndsAt())) {
                expireForRun(run.getId(), exception.getId(), now);
            }
        }
    }

    private void expireForRun(String runId, String exceptionId, Instant now) {
        if (runId == null || exceptionId == null || store == null) {
            return;
        }
        store.find(runId).ifPresent(run -> {
            if (!DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                return;
            }
            DeviceAnalysisException exception = run.getException();
            if (exception == null || !exceptionId.equals(exception.getId()) || !exception.isActive()) {
                return;
            }
            if (temporaryExceptionService != null) {
                temporaryExceptionService.deactivate(exception.getId());
            }
            endExceptionLocked(run, exception, DeviceAnalysisExceptionStatus.EXPIRED, "expired",
                    exception.getEndsAt() != null && exception.getEndsAt().isBefore(now)
                            ? exception.getEndsAt() : now,
                    auditLog, "EXCEPTION_EXPIRE", DiagnosticActor.system());
            store.save(run);
        });
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private DiagnosticRun loadDeviceAnalysisRun(String runId) {
        DiagnosticRun run = runService.getRun(runId);
        if (!DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            throw new BadRequestException(ERROR_INVALID_TOOL);
        }
        if (eventRecorder != null && !eventRecorder.isRunActive(run.getId())) {
            eventRecorder.flush();
        }
        return run;
    }

    private List<DeviceEvent> readEvents(DiagnosticRun run) {
        if (eventRecorder == null) {
            return Collections.emptyList();
        }
        return eventRecorder.listAllEvents(run);
    }

    private int droppedFor(DiagnosticRun run) {
        if (eventRecorder == null) {
            return run.getProgress() != null ? run.getProgress().getDropped() : 0;
        }
        return eventRecorder.getDropped(run);
    }
}
