package org.eblocker.server.common.statistics;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.analysis.AnalysisContext;
import org.eblocker.server.common.analysis.AnalysisContextRequest;
import org.eblocker.server.common.analysis.AnalysisSource;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.blocker.BlockerService;
import org.eblocker.server.common.blocker.Type;
import org.eblocker.server.common.blocker.TypeId;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.diagnostics.RuleReferenceResolver;
import org.eblocker.server.common.recorder.DeviceEventInstrumentationRegistry;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.recorder.DeviceEventSanitizer;
import org.eblocker.server.common.recorder.FilterDecisionEvent;
import org.eblocker.server.common.recorder.FilterDecisionRecorder;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.NotFoundException;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read-only query, classification and pagination service for personal-firewall
 * filter decisions (#97).
 *
 * <p>Classification is window- and scope-scoped and honest: same-layer mixed
 * outcomes ({@code mixedTime}) and mixed devices ({@code mixedDevices}) are
 * "partially blocked"; an allowed DNS/ACL check followed by a blocked
 * PATTERN/TLS/QUIC decision is a {@code stageMix} explanation and keeps the
 * target classified as blocked, never as partially blocked. The legacy
 * full-recording domain counters are not read or replaced here.</p>
 */
@Singleton
public class DecisionQueryService {

    public static final String SOURCE_ID = "pf.decisions";
    public static final String REASON_NO_DATA = "no_data";
    public static final String REASON_RECORDING_DISABLED = "recording_disabled";
    public static final String REASON_RETENTION_TRUNCATED = "retention_truncated";
    public static final String REASON_SCAN_TRUNCATED = "scan_truncated";
    public static final String REASON_SOURCE_UNAVAILABLE = "source_unavailable";
    public static final String REASON_DROPPED_EVENTS = "dropped_events";
    public static final String REASON_NOT_INSTRUMENTED = "not_instrumented";

    public static final String ERROR_INVALID_REQUEST = StatisticsQueryValidator.ERROR_INVALID_REQUEST;
    public static final String ERROR_INVALID_CONTEXT = AnalysisWindow.ERROR_INVALID_CONTEXT;
    public static final String ERROR_INVALID_DEVICE = AnalysisWindow.ERROR_INVALID_DEVICE;

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;
    public static final int DEFAULT_SCAN_BUDGET = 20000;
    public static final int MAX_CURSOR_LENGTH = 512;

    public static final String CLASS_ALLOWED = "allowed";
    public static final String CLASS_BLOCKED = "blocked";
    public static final String CLASS_PARTIAL = "partiallyBlocked";
    public static final String PARTIAL_MIXED_TIME = "mixedTime";
    public static final String PARTIAL_MIXED_DEVICES = "mixedDevices";

    public static final String VIEW_ALL = "all";
    public static final String VIEW_PARTIAL = "partial";
    public static final String VIEW_BLOCKED = "blocked";
    public static final String VIEW_ALLOWED = "allowed";

    private static final Set<String> VIEWS = Set.of(VIEW_ALL, VIEW_PARTIAL, VIEW_BLOCKED, VIEW_ALLOWED);
    private static final Set<String> DECISION_VALUES = Set.of("allowed", "blocked");
    private static final Set<String> STATS_QUERY_KEYS = Set.of(
            "preset", "from", "to", "deviceId", "view", "target", "layer", "decision", "cursor", "limit");
    private static final Set<String> DEVICE_QUERY_KEYS = Set.of(
            "preset", "from", "to", "view", "target", "layer", "decision", "cursor", "limit");
    private static final List<String> LAYER_ORDER = List.of(
            FilterDecisionEvent.LAYER_DNS, FilterDecisionEvent.LAYER_ACL,
            FilterDecisionEvent.LAYER_PATTERN, FilterDecisionEvent.LAYER_TLS,
            FilterDecisionEvent.LAYER_QUIC);

    private final Clock clock;
    private final AnalysisWindow analysisWindow;
    private final DeviceService deviceService;
    private final FilterDecisionRecorder recorder;
    private final RuleReferenceResolver ruleResolver;
    private final BlockerService blockerService;
    private final long retentionSeconds;
    private final int scanBudget;
    private volatile DeviceEventInstrumentationRegistry instrumentationRegistry;

    @Inject
    public DecisionQueryService(Clock clock,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                FilterDecisionRecorder recorder,
                                RuleReferenceResolver ruleResolver,
                                BlockerService blockerService,
                                @Named("domainRecorder.binLifetimeInSeconds") long retentionSeconds) {
        this(clock, analysisWindow, deviceService, recorder, ruleResolver, blockerService, retentionSeconds,
                DEFAULT_SCAN_BUDGET);
    }

    public DecisionQueryService(Clock clock,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                FilterDecisionRecorder recorder,
                                RuleReferenceResolver ruleResolver,
                                long retentionSeconds,
                                int scanBudget) {
        this(clock, analysisWindow, deviceService, recorder, ruleResolver, null, retentionSeconds, scanBudget);
    }

    public DecisionQueryService(Clock clock,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                FilterDecisionRecorder recorder,
                                RuleReferenceResolver ruleResolver,
                                BlockerService blockerService,
                                long retentionSeconds,
                                int scanBudget) {
        this.clock = clock;
        this.analysisWindow = analysisWindow;
        this.deviceService = deviceService;
        this.recorder = recorder;
        this.ruleResolver = ruleResolver;
        this.blockerService = blockerService;
        this.retentionSeconds = retentionSeconds > 0 ? retentionSeconds : 86400L;
        this.scanBudget = scanBudget > 0 ? scanBudget : DEFAULT_SCAN_BUDGET;
    }

    @Inject(optional = true)
    public void setInstrumentationRegistry(DeviceEventInstrumentationRegistry instrumentationRegistry) {
        this.instrumentationRegistry = instrumentationRegistry;
    }

    public FirewallDecisionsResponse query(Map<String, String> rawQuery) {
        return execute(null, rawQuery, false);
    }

    public FirewallDecisionsResponse queryForDevice(String deviceId, Map<String, String> rawQuery) {
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new NotFoundException("Device not found");
        }
        String trimmed = deviceId.trim();
        if (DeviceEventSanitizer.token(trimmed, FilterDecisionEvent.MAX_DEVICE_ID_LENGTH) == null) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        if (rawQuery != null && rawQuery.containsKey("deviceId")) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        return execute(trimmed, rawQuery, true);
    }

    private FirewallDecisionsResponse execute(String fixedDeviceId, Map<String, String> rawQuery, boolean deviceMode) {
        Map<String, String> query = rawQuery == null ? Collections.emptyMap() : rawQuery;
        Set<String> allowedKeys = deviceMode ? DEVICE_QUERY_KEYS : STATS_QUERY_KEYS;
        for (String key : query.keySet()) {
            if (key == null || !allowedKeys.contains(key)) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
        }
        String view = parseEnum(query.get("view"), VIEWS, VIEW_ALL, false);
        String layer = null;
        if (query.containsKey("layer")) {
            layer = FilterDecisionEvent.normalizeLayer(query.get("layer"));
            if (layer == null) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
        }
        String decision = null;
        if (query.containsKey("decision")) {
            String rawDecision = query.get("decision");
            String normalized = rawDecision != null ? rawDecision.trim().toLowerCase(Locale.ROOT) : null;
            if (normalized == null || !DECISION_VALUES.contains(normalized)) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            decision = normalized;
        }
        String target = null;
        if (query.containsKey("target")) {
            target = parseTarget(query.get("target"));
        }
        int limit = parseLimit(query.get("limit"));
        Cursor cursor = parseCursor(query.get("cursor"));

        if (deviceMode) {
            Device fixed = deviceService != null ? deviceService.getDeviceById(fixedDeviceId) : null;
            if (fixed == null) {
                throw new NotFoundException("Device not found");
            }
        }
        Map<String, String> contextQuery = new LinkedHashMap<>();
        if (query.containsKey("preset")) {
            contextQuery.put("preset", query.get("preset"));
        }
        if (query.containsKey("from")) {
            contextQuery.put("from", query.get("from"));
        }
        if (query.containsKey("to")) {
            contextQuery.put("to", query.get("to"));
        }
        if (!deviceMode && query.containsKey("deviceId")) {
            contextQuery.put("deviceId", query.get("deviceId"));
        }
        AnalysisContext context;
        try {
            context = analysisWindow.resolve(AnalysisContextRequest.fromQuery(contextQuery));
        } catch (BadRequestException e) {
            throw e;
        }
        String requestedDeviceId = deviceMode ? fixedDeviceId : context.getDeviceId();

        List<Device> selected = new ArrayList<>();
        Map<String, Device> devicesById = new HashMap<>();
        if (requestedDeviceId != null) {
            Device device = deviceService != null ? deviceService.getDeviceById(requestedDeviceId) : null;
            if (device == null) {
                if (deviceMode) {
                    throw new NotFoundException("Device not found");
                }
                throw new BadRequestException(ERROR_INVALID_DEVICE);
            }
            selected.add(device);
            devicesById.put(device.getId(), device);
        } else {
            Collection<Device> all = deviceService != null ? deviceService.getDevices(false) : null;
            if (all != null) {
                selected.addAll(all);
            }
            selected.sort(Comparator.comparing((Device d) -> d.getId() != null ? d.getId() : ""));
            for (Device device : selected) {
                if (device != null && device.getId() != null) {
                    devicesById.put(device.getId(), device);
                }
            }
        }

        boolean anyRecordingEnabled = false;
        boolean allRecordingEnabled = !selected.isEmpty();
        for (Device device : selected) {
            if (device != null && device.isDomainRecordingEnabled()) {
                anyRecordingEnabled = true;
            } else {
                allRecordingEnabled = false;
            }
        }
        boolean recordingEnabled = requestedDeviceId != null
                ? (selected.size() == 1 && selected.get(0).isDomainRecordingEnabled())
                : anyRecordingEnabled;

        Instant now = clock.instant();
        Instant retentionStart = now.minusSeconds(retentionSeconds);
        Instant requestedFrom = context.getFrom();
        Instant requestedTo = context.getTo();
        Instant effectiveTo = requestedTo.isAfter(now) ? now : requestedTo;
        boolean retentionClamped = requestedFrom.isBefore(retentionStart);
        Instant effectiveFrom = retentionClamped ? retentionStart : requestedFrom;
        boolean clampedOut = !effectiveFrom.isBefore(effectiveTo);
        if (clampedOut) {
            effectiveFrom = effectiveTo;
        }

        List<String> selectedIds = selected.stream()
                .map(Device::getId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
        Instant decisionStart = recorder != null ? recorder.getDecisionStart(selectedIds) : now;
        if (decisionStart != null) {
            if (!clampedOut) {
                if (!decisionStart.isBefore(effectiveTo)) {
                    effectiveFrom = effectiveTo;
                    clampedOut = true;
                } else if (decisionStart.isAfter(effectiveFrom)) {
                    effectiveFrom = decisionStart;
                }
            }
        }

        List<FilterDecisionEvent> windowEvents = new ArrayList<>();
        boolean sourceFailed = recorder == null;
        boolean scanTruncated = false;
        long dropped = 0;
        long scanned = 0;
        if (!clampedOut && recorder != null) {
            int remainingBudget = scanBudget;
            for (int i = 0; i < selected.size(); i++) {
                Device device = selected.get(i);
                if (device == null || device.getId() == null) {
                    continue;
                }
                if (remainingBudget <= 0) {
                    scanTruncated = true;
                    break;
                }
                int before = remainingBudget;
                FilterDecisionRecorder.DeviceReadResult result;
                try {
                    result = recorder.readDeviceEvents(device.getId(), effectiveFrom, effectiveTo, remainingBudget);
                } catch (RuntimeException e) {
                    sourceFailed = true;
                    continue;
                }
                if (result == null) {
                    sourceFailed = true;
                    continue;
                }
                if (result.storeFailed) {
                    sourceFailed = true;
                }
                if (result.truncated) {
                    scanTruncated = true;
                }
                dropped += result.dropped;
                int added = 0;
                for (FilterDecisionEvent event : result.events) {
                    if (event == null || event.getTs() == null) {
                        continue;
                    }
                    if (event.getTs().isBefore(effectiveFrom) || event.getTs().isAfter(effectiveTo)) {
                        continue;
                    }
                    if (!device.getId().equals(event.getDeviceId())) {
                        continue;
                    }
                    windowEvents.add(event);
                    added++;
                }
                scanned += added;
                remainingBudget = Math.max(0, before - added);
                if (remainingBudget <= 0 && i + 1 < selected.size()) {
                    scanTruncated = true;
                }
            }
        }

        List<FilterDecisionEvent> decisionEvents = new ArrayList<>();
        List<FilterDecisionEvent> connectionEvents = new ArrayList<>();
        for (FilterDecisionEvent event : windowEvents) {
            if (event != null && event.isConnection()) {
                connectionEvents.add(event);
            } else if (event != null) {
                decisionEvents.add(event);
            }
        }
        Map<String, DeviceTargetStats> deviceTargetStats = buildDeviceTargetStats(decisionEvents);
        Map<String, TargetStats> targetStats = buildTargetStats(deviceTargetStats, requestedDeviceId != null);

        FirewallDecisionsResponse response = new FirewallDecisionsResponse();
        response.context.from = effectiveFrom;
        response.context.to = effectiveTo;
        response.context.timezone = context.getTimezone();
        response.context.deviceId = requestedDeviceId;
        response.context.retentionStart = retentionStart;

        response.coverage.decisionStart = decisionStart;
        response.coverage.recordingEnabled = recordingEnabled;
        response.coverage.truncated = dropped > 0;
        response.coverage.dropped = dropped;

        String sourceStatus;
        String sourceReason;
        if (windowEvents.isEmpty()) {
            sourceStatus = StatisticsEnvelope.SOURCE_MISSING;
            if (sourceFailed) {
                sourceReason = REASON_SOURCE_UNAVAILABLE;
            } else if (!recordingEnabled) {
                sourceReason = REASON_RECORDING_DISABLED;
            } else if (retentionClamped) {
                sourceReason = REASON_RETENTION_TRUNCATED;
            } else {
                sourceReason = REASON_NO_DATA;
            }
        } else if (sourceFailed) {
            sourceStatus = StatisticsEnvelope.SOURCE_PARTIAL;
            sourceReason = REASON_SOURCE_UNAVAILABLE;
        } else if (scanTruncated) {
            sourceStatus = StatisticsEnvelope.SOURCE_PARTIAL;
            sourceReason = REASON_SCAN_TRUNCATED;
        } else if (dropped > 0) {
            sourceStatus = StatisticsEnvelope.SOURCE_PARTIAL;
            sourceReason = REASON_DROPPED_EVENTS;
        } else if (!recordingEnabled || !allRecordingEnabled) {
            sourceStatus = StatisticsEnvelope.SOURCE_PARTIAL;
            sourceReason = REASON_RECORDING_DISABLED;
        } else if (retentionClamped) {
            sourceStatus = StatisticsEnvelope.SOURCE_PARTIAL;
            sourceReason = REASON_RETENTION_TRUNCATED;
        } else {
            sourceStatus = StatisticsEnvelope.SOURCE_MEASURED;
            sourceReason = null;
        }
        response.coverage.sources.add(new AnalysisSource(SOURCE_ID, sourceStatus, sourceReason, decisionStart));
        response.coverage.layers = buildLayerCoverage(windowEvents, now);

        long allowedCount = 0;
        long blockedCount = 0;
        long partialTargets = 0;
        long stageMixTargets = 0;
        for (FilterDecisionEvent event : decisionEvents) {
            if ("allowed".equals(event.getDecision())) {
                allowedCount++;
            } else if ("blocked".equals(event.getDecision())) {
                blockedCount++;
            }
        }
        for (TargetStats stats : targetStats.values()) {
            if (stats != null) {
                if (CLASS_PARTIAL.equals(stats.targetClass)) {
                    partialTargets++;
                }
                if (stats.stageMix) {
                    stageMixTargets++;
                }
            }
        }
        response.summary.attempts = decisionEvents.size();
        response.summary.allowed = allowedCount;
        response.summary.blocked = blockedCount;
        response.summary.targets = targetStats.size();
        response.summary.partialTargets = partialTargets;
        response.summary.stageMixTargets = stageMixTargets;
        response.summary.scanTruncated = scanTruncated;

        List<FilterDecisionEvent> sorted = new ArrayList<>(decisionEvents);
        if (target != null || layer != null) {
            sorted.addAll(connectionEvents);
        }
        sorted.sort(DECISION_ORDER);

        List<FilterDecisionEvent> matching = new ArrayList<>();
        for (FilterDecisionEvent event : sorted) {
            if (target != null && !target.equals(event.getTarget())) {
                continue;
            }
            if (layer != null && !layer.equals(event.getLayer())) {
                continue;
            }
            if (decision != null && !decision.equals(event.getDecision())) {
                continue;
            }
            TargetStats stats = targetStats.get(event.getTarget());
            if (event.isConnection()) {
                if (stats == null) {
                    // Connection-only target has no decision classification; only
                    // expose context rows for the unfiltered view.
                    if (!VIEW_ALL.equals(view)) {
                        continue;
                    }
                } else if (!VIEW_ALL.equals(view) && !matchesView(view, stats.targetClass)) {
                    continue;
                }
            } else {
                String targetClass = stats != null ? stats.targetClass : CLASS_ALLOWED;
                if (!VIEW_ALL.equals(view) && !matchesView(view, targetClass)) {
                    continue;
                }
            }
            if (cursor != null && compareToCursor(event, cursor) <= 0) {
                continue;
            }
            matching.add(event);
        }
        boolean hasMore = matching.size() > limit;
        List<FilterDecisionEvent> pageEvents = hasMore
                ? new ArrayList<>(matching.subList(0, limit)) : matching;

        Map<RuleCacheKey, RuleReferenceResolver.RuleResolution> resolutionCache = new HashMap<>();
        BlockerIdLookup blockerIds = new BlockerIdLookup();
        for (FilterDecisionEvent event : pageEvents) {
            response.items.add(buildItem(event, targetStats.get(event.getTarget()), devicesById,
                    resolutionCache, blockerIds));
        }
        response.page.limit = limit;
        response.page.hasMore = hasMore;
        response.page.scanned = scanned;
        response.page.nextCursor = hasMore && !pageEvents.isEmpty()
                ? encodeCursor(pageEvents.get(pageEvents.size() - 1)) : null;
        return response;
    }

    private FirewallDecisionsResponse.Item buildItem(FilterDecisionEvent event, TargetStats stats,
                                                     Map<String, Device> devicesById,
                                                     Map<RuleCacheKey, RuleReferenceResolver.RuleResolution> cache,
                                                     BlockerIdLookup blockerIds) {
        FirewallDecisionsResponse.Item item = new FirewallDecisionsResponse.Item();
        item.id = event.getDeviceId() + ":" + event.getSeq();
        item.ts = event.getTs();
        item.device.id = event.getDeviceId();
        Device device = devicesById.get(event.getDeviceId());
        String name = device != null ? device.getName() : null;
        item.device.name = name != null && !name.trim().isEmpty() ? name : event.getDeviceId();
        item.target = event.getTarget();
        item.layer = event.getLayer();
        item.source = event.getSource();
        item.decision = event.getDecision();
        item.kind = event.isConnection() ? FilterDecisionEvent.KIND_CONNECTION : null;
        if (stats != null) {
            item.targetClass = stats.targetClass;
            item.partialReasons = new ArrayList<>(stats.partialReasons);
            item.stageMix = stats.stageMix;
        } else if (event.isConnection()) {
            item.targetClass = null;
            item.stageMix = false;
        } else {
            item.targetClass = CLASS_ALLOWED;
            item.stageMix = false;
        }
        DeviceEventRule rule = event.getRule();
        RuleReferenceResolver.RuleResolution resolution = null;
        RuleCacheKey cacheKey = rule == null ? new RuleCacheKey("none", null, null, null)
                : new RuleCacheKey(rule.getType(), rule.getRuleId(), rule.getListId(), event.getRuleScope());
        if (rule != null && ruleResolver != null) {
            try {
                if (cache.containsKey(cacheKey)) {
                    resolution = cache.get(cacheKey);
                } else {
                    resolution = ruleResolver.resolve(rule, event.getRuleScope());
                    cache.put(cacheKey, resolution);
                }
            } catch (RuntimeException e) {
                resolution = null;
            }
        }
        String type = rule != null && rule.getType() != null
                ? rule.getType().toLowerCase(Locale.ROOT) : "none";
        item.rule.type = type;
        item.rule.ruleId = rule != null ? rule.getRuleId() : null;
        item.rule.listId = rule != null ? rule.getListId() : null;
        item.rule.profileId = rule != null ? rule.getProfileId() : null;
        item.rule.scope = event.getRuleScope();
        String resolvedName = resolution != null ? resolution.listName : null;
        item.rule.listName = resolvedName != null ? resolvedName
                : (rule != null ? rule.getListName() : null);
        if ("pattern".equals(type) && rule != null) {
            item.rule.ruleDefinition = rule.getRuleId();
        } else if ("central".equals(type)) {
            item.rule.ruleDefinition = item.rule.listName != null
                    ? item.rule.listName : (rule != null ? rule.getRuleId() : null);
        } else {
            item.rule.ruleDefinition = null;
        }
        String ruleState;
        if (rule == null || "none".equals(type)) {
            ruleState = RuleReferenceResolver.STATE_NO_RULE;
        } else if (ruleResolver == null) {
            ruleState = RuleReferenceResolver.STATE_LOOKUP_FAILED;
        } else if (resolution == null) {
            ruleState = RuleReferenceResolver.STATE_LOOKUP_FAILED;
        } else {
            ruleState = resolution.ruleState();
        }
        item.ruleState = ruleState;
        item.jump = buildJump(event, type, ruleState, resolution, blockerIds);
        return item;
    }

    private FirewallDecisionsResponse.Jump buildJump(FilterDecisionEvent event, String type, String ruleState,
                                                      RuleReferenceResolver.RuleResolution resolution,
                                                      BlockerIdLookup blockerIds) {
        FirewallDecisionsResponse.Jump jump = new FirewallDecisionsResponse.Jump();
        jump.kind = "none";
        if ("list".equals(type) || "pattern".equals(type)) {
            Integer listId = event.getRule() != null ? event.getRule().getListId() : null;
            Integer blockerId = listId != null && RuleReferenceResolver.isListJumpAllowed(ruleState)
                    ? blockerIds.resolve(type, listId) : null;
            if (blockerId != null) {
                jump.kind = "filterList";
                jump.listId = blockerId;
                jump.ruleId = event.getRule().getRuleId();
                if ("pattern".equals(type) && event.getRule().getRuleId() != null) {
                    jump.highlight = event.getRule().getRuleId();
                } else {
                    jump.highlight = event.getTarget();
                }
            }
        } else if ("central".equals(type)) {
            if (RuleReferenceResolver.STATE_ACTIVE.equals(ruleState)) {
                jump.kind = "centralRule";
                jump.deviceId = event.getDeviceId();
                jump.ruleId = event.getRule() != null ? event.getRule().getRuleId() : null;
                String domain = resolution != null && resolution.listName != null
                        ? resolution.listName
                        : (event.getRule() != null && event.getRule().getListName() != null
                        ? event.getRule().getListName() : event.getTarget());
                jump.highlight = domain;
            }
        } else if ("exception".equals(type)) {
            jump.kind = "deviceAnalysis";
            jump.deviceId = event.getDeviceId();
            jump.ruleId = event.getRule() != null ? event.getRule().getRuleId() : null;
        } else if ("https_exception".equals(type)) {
            if (RuleReferenceResolver.STATE_ACTIVE.equals(ruleState)) {
                jump.kind = "httpsException";
                jump.highlight = event.getTarget();
            }
        }
        return jump;
    }

    private Map<String, DeviceTargetStats> buildDeviceTargetStats(List<FilterDecisionEvent> events) {
        Map<String, DeviceTargetStats> stats = new HashMap<>();
        for (FilterDecisionEvent event : events) {
            if (event == null || event.getTarget() == null) {
                continue;
            }
            String key = event.getDeviceId() + "\u0000" + event.getTarget();
            DeviceTargetStats dt = stats.computeIfAbsent(key, k -> new DeviceTargetStats());
            String layer = event.getLayer();
            if ("blocked".equals(event.getDecision())) {
                dt.blockedLayers.add(layer);
            } else if ("allowed".equals(event.getDecision())) {
                dt.allowedLayers.add(layer);
            }
        }
        for (DeviceTargetStats dt : stats.values()) {
            dt.compute();
        }
        return stats;
    }

    private Map<String, TargetStats> buildTargetStats(Map<String, DeviceTargetStats> deviceTargetStats,
                                                      boolean singleDeviceScope) {
        Map<String, TargetStats> targets = new LinkedHashMap<>();
        for (Map.Entry<String, DeviceTargetStats> entry : deviceTargetStats.entrySet()) {
            String key = entry.getKey();
            int sep = key.indexOf('\u0000');
            if (sep < 0) {
                continue;
            }
            String deviceId = key.substring(0, sep);
            String target = key.substring(sep + 1);
            TargetStats ts = targets.computeIfAbsent(target, k -> new TargetStats());
            ts.byDevice.put(deviceId, entry.getValue());
        }
        for (TargetStats ts : targets.values()) {
            ts.compute(singleDeviceScope);
        }
        return targets;
    }

    private List<FirewallDecisionsResponse.LayerCoverage> buildLayerCoverage(List<FilterDecisionEvent> events,
                                                                            Instant now) {
        Map<String, Long> counts = new HashMap<>();
        for (FilterDecisionEvent event : events) {
            if (event != null && event.getLayer() != null) {
                counts.merge(event.getLayer(), 1L, Long::sum);
            }
        }
        List<FirewallDecisionsResponse.LayerCoverage> result = new ArrayList<>();
        for (String layer : LAYER_ORDER) {
            FirewallDecisionsResponse.LayerCoverage coverage = new FirewallDecisionsResponse.LayerCoverage();
            coverage.layer = layer;
            long count = counts.getOrDefault(layer, 0L);
            coverage.events = count;
            if (FilterDecisionEvent.LAYER_TLS.equals(layer) || FilterDecisionEvent.LAYER_QUIC.equals(layer)) {
                if (count > 0) {
                    coverage.status = "measured";
                    coverage.reason = null;
                } else if (isSinkInstrumented(layer, now)) {
                    coverage.status = "missing";
                    coverage.reason = REASON_NO_DATA;
                } else {
                    coverage.status = "missing";
                    coverage.reason = REASON_NOT_INSTRUMENTED;
                }
            } else {
                coverage.status = count > 0 ? "measured" : "missing";
                coverage.reason = count > 0 ? null : REASON_NO_DATA;
            }
            result.add(coverage);
        }
        return result;
    }

    private boolean isSinkInstrumented(String layer, Instant now) {
        DeviceEventInstrumentationRegistry registry = instrumentationRegistry;
        if (registry == null) {
            return false;
        }
        String source = FilterDecisionEvent.LAYER_TLS.equals(layer)
                ? DeviceEventInstrumentationRegistry.SOURCE_TLS_FORWARDER
                : DeviceEventInstrumentationRegistry.SOURCE_QUIC_PROXY;
        long nowMillis = now != null ? now.toEpochMilli() : clock.millis();
        try {
            return registry.isSourceRegistered(source, nowMillis);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean matchesView(String view, String targetClass) {
        switch (view) {
            case VIEW_PARTIAL:
                return CLASS_PARTIAL.equals(targetClass);
            case VIEW_BLOCKED:
                return CLASS_BLOCKED.equals(targetClass);
            case VIEW_ALLOWED:
                return CLASS_ALLOWED.equals(targetClass);
            default:
                return true;
        }
    }

    private static String parseEnum(String raw, Set<String> allowed, String defaultValue, boolean mandatory) {
        if (raw == null) {
            if (mandatory) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            return defaultValue;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || !allowed.contains(normalized)) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        return normalized;
    }

    private static String parseTarget(String raw) {
        if (raw == null) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > FilterDecisionEvent.MAX_TARGET_LENGTH
                || trimmed.indexOf('/') >= 0 || trimmed.indexOf('?') >= 0
                || trimmed.indexOf('#') >= 0 || trimmed.indexOf('@') >= 0) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        String normalized = DeviceEventSanitizer.normalizeDomain(trimmed);
        if (normalized == null) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        return normalized;
    }

    private static int parseLimit(String raw) {
        if (raw == null) {
            return DEFAULT_LIMIT;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || !trimmed.matches("[0-9]+")) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        int value;
        try {
            value = Integer.parseInt(trimmed);
        } catch (NumberFormatException e) {
            throw new BadRequestException(ERROR_INVALID_REQUEST, e);
        }
        if (value < 1 || value > MAX_LIMIT) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        return value;
    }

    private static String encodeCursor(FilterDecisionEvent event) {
        String raw = "v1|" + event.getTs().toEpochMilli() + "|" + event.getSeq() + "|" + event.getDeviceId();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static Cursor parseCursor(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_CURSOR_LENGTH) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(trimmed);
            String value = new String(decoded, StandardCharsets.UTF_8);
            String[] parts = value.split("\\|", 4);
            if (parts.length != 4 || !"v1".equals(parts[0])) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            long ts = Long.parseLong(parts[1]);
            long seq = Long.parseLong(parts[2]);
            if (seq <= 0 || parts[3].isEmpty()
                    || DeviceEventSanitizer.token(parts[3], FilterDecisionEvent.MAX_DEVICE_ID_LENGTH) == null) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            Cursor cursor = new Cursor();
            cursor.ts = Instant.ofEpochMilli(ts);
            cursor.seq = seq;
            cursor.deviceId = parts[3];
            return cursor;
        } catch (BadRequestException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new BadRequestException(ERROR_INVALID_REQUEST, e);
        }
    }

    private static final Comparator<FilterDecisionEvent> DECISION_ORDER = (a, b) -> {
        int cmp = compareInstantDesc(a.getTs(), b.getTs());
        if (cmp != 0) {
            return cmp;
        }
        String da = a.getDeviceId() != null ? a.getDeviceId() : "";
        String db = b.getDeviceId() != null ? b.getDeviceId() : "";
        cmp = da.compareTo(db);
        if (cmp != 0) {
            return cmp;
        }
        return Long.compare(b.getSeq(), a.getSeq());
    };

    private static int compareToCursor(FilterDecisionEvent event, Cursor cursor) {
        int cmp = compareInstantDesc(event.getTs(), cursor.ts);
        if (cmp != 0) {
            return cmp;
        }
        String deviceId = event.getDeviceId() != null ? event.getDeviceId() : "";
        cmp = deviceId.compareTo(cursor.deviceId);
        if (cmp != 0) {
            return cmp;
        }
        return Long.compare(cursor.seq, event.getSeq());
    }

    private static int compareInstantDesc(Instant a, Instant b) {
        if (a == null && b == null) {
            return 0;
        }
        if (a == null) {
            return 1;
        }
        if (b == null) {
            return -1;
        }
        return b.compareTo(a);
    }

    /**
     * Per-query resolution of underlying filter-list references to the Blocker
     * API id exposed by {@code /api/blockers/}. Pseudo ids are process-local, so
     * resolution happens on every query against a fresh definition snapshot and
     * distinct list references are cached only within this response.
     */
    private final class BlockerIdLookup {
        private final Map<TypeId, Integer> resolved = new HashMap<>();
        private Function<TypeId, Integer> lookup;

        Integer resolve(String type, Integer listId) {
            if (blockerService == null || type == null || listId == null) {
                return null;
            }
            Type blockerType;
            if ("list".equals(type)) {
                blockerType = Type.DOMAIN;
            } else if ("pattern".equals(type)) {
                blockerType = Type.PATTERN;
            } else {
                return null;
            }
            TypeId typeId = new TypeId(blockerType, listId);
            if (resolved.containsKey(typeId)) {
                return resolved.get(typeId);
            }
            Integer id = null;
            try {
                if (lookup == null) {
                    lookup = blockerService.blockerIdLookup();
                }
                if (lookup != null) {
                    id = lookup.apply(typeId);
                }
            } catch (RuntimeException e) {
                id = null;
            }
            resolved.put(typeId, id);
            return id;
        }
    }

    private record RuleCacheKey(String type, String ruleId, Integer listId, String scope) {
    }

    private static final class Cursor {
        Instant ts;
        long seq;
        String deviceId;
    }

    private static final class DeviceTargetStats {
        final Set<String> blockedLayers = new HashSet<>();
        final Set<String> allowedLayers = new HashSet<>();
        boolean mixedTime;
        boolean anyBlocked;
        boolean stageMix;
        String status;

        void compute() {
            mixedTime = false;
            anyBlocked = !blockedLayers.isEmpty();
            for (String layer : blockedLayers) {
                if (allowedLayers.contains(layer)) {
                    mixedTime = true;
                    break;
                }
            }
            boolean entryAllowed = allowedLayers.contains(FilterDecisionEvent.LAYER_DNS)
                    || allowedLayers.contains(FilterDecisionEvent.LAYER_ACL);
            boolean connectionBlocked = blockedLayers.contains(FilterDecisionEvent.LAYER_PATTERN)
                    || blockedLayers.contains(FilterDecisionEvent.LAYER_TLS)
                    || blockedLayers.contains(FilterDecisionEvent.LAYER_QUIC);
            stageMix = entryAllowed && connectionBlocked;
            status = mixedTime ? CLASS_PARTIAL : (anyBlocked ? CLASS_BLOCKED : CLASS_ALLOWED);
        }
    }

    private static final class TargetStats {
        final Map<String, DeviceTargetStats> byDevice = new LinkedHashMap<>();
        String targetClass;
        final List<String> partialReasons = new ArrayList<>();
        boolean stageMix;

        void compute(boolean singleDeviceScope) {
            boolean mixedTime = false;
            boolean stage = false;
            boolean anyBlocked = false;
            boolean anyBlockedDevice = false;
            boolean anyAllowedDevice = false;
            for (DeviceTargetStats dt : byDevice.values()) {
                if (dt == null) {
                    continue;
                }
                if (dt.mixedTime) {
                    mixedTime = true;
                }
                if (dt.stageMix) {
                    stage = true;
                }
                if (dt.anyBlocked) {
                    anyBlocked = true;
                }
                if (CLASS_BLOCKED.equals(dt.status)) {
                    anyBlockedDevice = true;
                } else if (CLASS_ALLOWED.equals(dt.status)) {
                    anyAllowedDevice = true;
                }
            }
            boolean mixedDevices = !singleDeviceScope && anyBlockedDevice && anyAllowedDevice;
            partialReasons.clear();
            if (mixedTime) {
                partialReasons.add(PARTIAL_MIXED_TIME);
            }
            if (mixedDevices) {
                partialReasons.add(PARTIAL_MIXED_DEVICES);
            }
            if (mixedTime || mixedDevices) {
                targetClass = CLASS_PARTIAL;
            } else if (anyBlocked) {
                targetClass = CLASS_BLOCKED;
            } else {
                targetClass = CLASS_ALLOWED;
            }
            stageMix = stage;
        }
    }
}
