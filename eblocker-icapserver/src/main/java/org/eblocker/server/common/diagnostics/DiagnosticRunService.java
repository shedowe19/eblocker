package org.eblocker.server.common.diagnostics;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.analysis.AnalysisContext;
import org.eblocker.server.common.analysis.AnalysisContextRequest;
import org.eblocker.server.common.analysis.AnalysisMarker;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.recorder.DeviceEventQueryResult;
import org.eblocker.server.common.recorder.DeviceEventInstrumentationRegistry;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventStage;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Lifecycle service for diagnostic tool runs.
 *
 * Runs are persisted in Redis and survive navigation/reload. Active runs have
 * a bounded duration per tool; finished runs are kept for a configurable TTL
 * (default 1 h, max 24 h). Factory reset wipes Redis; Developer Mode
 * deactivation cancels active runs and removes all {@code analysis:*} keys.
 */
@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, initPriority = 20, allowUninitializedCalls = true)
public class DiagnosticRunService {

    public static final String ERROR_INVALID_TOOL = "adminconsole.diagnostics.error.invalidTool";
    public static final String ERROR_TOOL_NOT_FOUND = "adminconsole.diagnostics.error.toolNotFound";
    public static final String ERROR_INVALID_PARAMS = "adminconsole.diagnostics.error.invalidParams";
    public static final String ERROR_INVALID_ORIGIN = "adminconsole.diagnostics.error.invalidOrigin";
    public static final String ERROR_DEVICE_REQUIRED = "adminconsole.diagnostics.error.deviceRequired";
    public static final String ERROR_INVALID_DEVICE = "adminconsole.diagnostics.error.invalidDevice";
    public static final String ERROR_INVALID_STATE = "adminconsole.diagnostics.error.invalidState";
    public static final String ERROR_NOT_FOUND = "adminconsole.diagnostics.error.notFound";
    public static final String ERROR_CONFLICT_DEVICE = "adminconsole.diagnostics.error.conflictActiveDevice";
    public static final String ERROR_CONFLICT_LIMIT = "adminconsole.diagnostics.error.conflictMaxConcurrent";
    public static final String ERROR_CONFLICT_MANUAL_RECORDING =
            "adminconsole.diagnostics.error.conflictActiveManualRecording";
    public static final String ERROR_CONFLICT_REPORT =
            "adminconsole.diagnostics.error.conflictActiveDiagnosticsReport";
    public static final String ERROR_CONFLICT_TOR_PROBE =
            "adminconsole.diagnostics.error.conflictActiveTorProbe";
    public static final String ERROR_INVALID_MARKER = "adminconsole.diagnostics.error.invalidMarker";
    public static final String ERROR_MARKER_LIMIT = "adminconsole.diagnostics.error.markerLimit";
    public static final String ERROR_INVALID_EXCEPTION = "adminconsole.diagnostics.error.invalidException";
    public static final String ERROR_CONFLICT_EXCEPTION = "adminconsole.diagnostics.error.conflictActiveException";
    public static final String ERROR_EXCEPTION_LIMIT = "adminconsole.diagnostics.error.exceptionLimit";
    public static final String ERROR_TIMEOUT = "adminconsole.diagnostics.error.timeout";
    public static final String ERROR_FAILED = "adminconsole.diagnostics.error.runFailed";
    public static final String ERROR_INTERRUPTED = "adminconsole.diagnostics.error.interrupted";
    public static final String ERROR_INACTIVE = "adminconsole.developer.error.inactive";

    public static final long MAX_TTL_SECONDS = 24L * 3600L;
    public static final long DEFAULT_TTL_SECONDS = 3600L;
    public static final int DEFAULT_MAX_MARKERS = 20;
    public static final int MAX_MARKERS_LIMIT = 100;
    public static final long DEFAULT_PRE_ROLL_SECONDS = 120L;
    public static final long MAX_PRE_ROLL_SECONDS = 600L;
    public static final long DEFAULT_RECENT_LIMIT = 20L;
    public static final int DEFAULT_AUDIT_LIMIT = 50;
    public static final int MAX_AUDIT_LIMIT = 500;

    private static final Logger log = LoggerFactory.getLogger(DiagnosticRunService.class);
    private static final Set<String> ALLOWED_CONTEXT_PARAMS = Set.of(
            "preset", "from", "to", "compare", "unit", "markerAt", "markerLabel");
    private static final Set<String> ALLOWED_ORIGIN_QUERY_KEYS = Set.of(
            "tab", "view", "tool", "returnTo", "origin", "subtab",
            "preset", "from", "to", "compare", "unit", "deviceId", "markerAt", "markerLabel");
    private static final String DURATION_PARAM = "durationSeconds";
    private static final int MAX_VIEW_LENGTH = 200;
    private static final int DEFAULT_RECENT_LIMIT_INT = 20;
    private static final int MAX_RECENT_LIMIT = 100;
    private static final int MAX_MARKER_LABEL_LENGTH = 200;
    private static final Pattern RUN_ID_PATTERN = Pattern.compile("^run-[0-9a-f]{24}$");
    private static final Set<Long> DEVICE_ANALYSIS_DURATIONS = Set.of(300L, 600L, 900L, 1800L);
    private static final String API_BASE = "/api/adminconsole/diagnostic-tools";

    private final DiagnosticToolRegistry registry;
    private final DiagnosticRunStore store;
    private volatile DeviceEventInstrumentationRegistry instrumentationRegistry;
    private final AnalysisWindow analysisWindow;
    private final DeviceService deviceService;
    private final DeveloperModeService developerModeService;
    private final DiagnosticRunAuditLog auditLog;
    private final DiagnosticAuditStore auditStore;
    private final DeviceEventRecorder eventRecorder;
    private final Clock clock;
    private final ScheduledExecutorService scheduler;
    private final long runTtlSeconds;
    private final int maxConcurrentRuns;
    private final long maintenanceIntervalSeconds;
    private final int maxMarkers;
    private final long preRollSeconds;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Object lock = new Object();
    private final Map<String, DiagnosticToolRunner> runners = new ConcurrentHashMap<>();
    private final Map<String, PreparingState> preparingRuns = new HashMap<>();
    private volatile DeviceAnalysisHook deviceAnalysisHook;
    private boolean initialized;
    private boolean scheduled;

    /**
     * Lifecycle hook implemented by the P4 device-analysis service. All
     * callbacks run while the run service lock is held.
     */
    public interface DeviceAnalysisHook {
        default void onRunAccess(DiagnosticRun run, Instant now) {
        }

        default void onRunFinishing(DiagnosticRun run, DiagnosticRunState state, Instant now) {
        }

        default void onRunRemoved(String runId) {
        }

        default void onMaintenance(Instant now) {
        }

        default void onAllCleared() {
        }
    }

    /**
     * Action executed under the run service lock for P4 exception mutations.
     */
    public interface LockedRunAction<T> {
        T apply(DiagnosticRun run, Instant now, Runnable save);
    }

    @Inject
    public DiagnosticRunService(DiagnosticToolRegistry registry,
                                DiagnosticRunStore store,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                DeveloperModeService developerModeService,
                                DiagnosticRunAuditLog auditLog,
                                DiagnosticAuditStore auditStore,
                                DeviceEventRecorder eventRecorder,
                                Clock clock,
                                @Named("analysis.run.ttlSeconds") long runTtlSeconds,
                                @Named("analysis.run.maxConcurrent") int maxConcurrentRuns,
                                @Named("analysis.run.maintenanceIntervalSeconds") long maintenanceIntervalSeconds,
                                @Named("analysis.run.maxMarkers") int maxMarkers,
                                @Named("analysis.run.preRollSeconds") long preRollSeconds,
                                @Named("lowPrioScheduledExecutor") ScheduledExecutorService scheduler) {
        this.registry = registry;
        this.store = store;
        this.analysisWindow = analysisWindow;
        this.deviceService = deviceService;
        this.developerModeService = developerModeService;
        this.auditLog = auditLog;
        this.auditStore = auditStore;
        this.eventRecorder = eventRecorder;
        this.clock = clock;
        this.scheduler = scheduler;
        this.runTtlSeconds = clampTtl(runTtlSeconds);
        this.maxConcurrentRuns = Math.max(1, maxConcurrentRuns);
        this.maintenanceIntervalSeconds = maintenanceIntervalSeconds > 0 ? maintenanceIntervalSeconds : 30L;
        this.maxMarkers = clampMaxMarkers(maxMarkers);
        this.preRollSeconds = clampPreRollSeconds(preRollSeconds);
        if (developerModeService != null) {
            developerModeService.addTeardownListener(this::onDeveloperModeDeactivated);
        }
    }

    @Inject
    public void setInstrumentationRegistry(DeviceEventInstrumentationRegistry instrumentationRegistry) {
        this.instrumentationRegistry = instrumentationRegistry;
    }

    /**
     * Compatible constructor without an event recorder (events endpoint then
     * returns an empty page with missing-stage markers).
     */
    public DiagnosticRunService(DiagnosticToolRegistry registry,
                                DiagnosticRunStore store,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                DeveloperModeService developerModeService,
                                DiagnosticRunAuditLog auditLog,
                                DiagnosticAuditStore auditStore,
                                Clock clock,
                                long runTtlSeconds,
                                int maxConcurrentRuns,
                                long maintenanceIntervalSeconds,
                                int maxMarkers,
                                long preRollSeconds,
                                ScheduledExecutorService scheduler) {
        this(registry, store, analysisWindow, deviceService, developerModeService, auditLog, auditStore,
                null, clock, runTtlSeconds, maxConcurrentRuns, maintenanceIntervalSeconds,
                maxMarkers, preRollSeconds, scheduler);
    }

    /**
     * Backwards-compatible constructor for callers that do not need bounded
     * audit persistence (defaults: 20 markers, 120 s pre-roll).
     */
    public DiagnosticRunService(DiagnosticToolRegistry registry,
                                DiagnosticRunStore store,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                DeveloperModeService developerModeService,
                                DiagnosticRunAuditLog auditLog,
                                Clock clock,
                                long runTtlSeconds,
                                int maxConcurrentRuns,
                                long maintenanceIntervalSeconds,
                                ScheduledExecutorService scheduler) {
        this(registry, store, analysisWindow, deviceService, developerModeService, auditLog, null, null, clock,
                runTtlSeconds, maxConcurrentRuns, maintenanceIntervalSeconds,
                DEFAULT_MAX_MARKERS, DEFAULT_PRE_ROLL_SECONDS, scheduler);
    }

    public static long clampTtl(long ttlSeconds) {
        if (ttlSeconds <= 0) {
            return DEFAULT_TTL_SECONDS;
        }
        return Math.min(ttlSeconds, MAX_TTL_SECONDS);
    }

    public static int clampMaxMarkers(int value) {
        if (value <= 0) {
            return DEFAULT_MAX_MARKERS;
        }
        return Math.min(value, MAX_MARKERS_LIMIT);
    }

    public static long clampPreRollSeconds(long value) {
        if (value <= 0) {
            return DEFAULT_PRE_ROLL_SECONDS;
        }
        return Math.min(value, MAX_PRE_ROLL_SECONDS);
    }

    public long getRunTtlSeconds() {
        return runTtlSeconds;
    }

    public int getMaxConcurrentRuns() {
        return maxConcurrentRuns;
    }

    public int getMaxMarkers() {
        return maxMarkers;
    }

    public long getPreRollSeconds() {
        return preRollSeconds;
    }

    public void setDeviceAnalysisHook(DeviceAnalysisHook hook) {
        this.deviceAnalysisHook = hook;
    }

    public <T> T withRunLocked(String id, LockedRunAction<T> action) {
        if (action == null) {
            throw new IllegalArgumentException("Run action must not be null");
        }
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadForAccessLocked(id, now);
            syncRunnerLocked(run, now);
            syncProgressLocked(run);
            Runnable save = () -> {
                enrichRunLocked(run);
                store.save(run);
            };
            T result = action.apply(run, now, save);
            enrichRunLocked(run);
            store.save(run);
            return result;
        }
    }

    public void registerRunner(String toolId, DiagnosticToolRunner runner) {
        if (toolId == null || toolId.trim().isEmpty()) {
            throw new IllegalArgumentException("Tool id must not be empty");
        }
        if (runner == null) {
            runners.remove(toolId);
        } else {
            runners.put(toolId, runner);
        }
    }

    @SubSystemInit
    public void init() {
        synchronized (lock) {
            if (initialized) {
                return;
            }
            initialized = true;
            recoverInterruptedRuns();
            if (scheduler != null && !scheduled) {
                scheduled = true;
                scheduler.scheduleWithFixedDelay(this::runScheduledMaintenance,
                        maintenanceIntervalSeconds, maintenanceIntervalSeconds, TimeUnit.SECONDS);
            }
        }
    }

    private void runScheduledMaintenance() {
        try {
            runMaintenance();
        } catch (RuntimeException e) {
            log.warn("Diagnostic run maintenance failed: {}", e.getClass().getSimpleName());
        }
    }

    public DiagnosticRun startRun(DiagnosticRunRequest request, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        if (request == null || request.getTool() == null || request.getTool().trim().isEmpty()) {
            throw new BadRequestException(ERROR_INVALID_TOOL);
        }
        String toolId = request.getTool().trim();
        DiagnosticToolDescriptor descriptor = registry.find(toolId)
                .orElseThrow(() -> new NotFoundException(ERROR_TOOL_NOT_FOUND));
        if (descriptor.getGating() == DiagnosticToolGating.DEVELOPER_MODE && !isDeveloperModeActive()) {
            throw new ForbiddenException(ERROR_INACTIVE);
        }

        String deviceId = normalizeDeviceId(request.getDeviceId());
        if (descriptor.isDeviceRequired() && deviceId == null) {
            throw new BadRequestException(ERROR_DEVICE_REQUIRED);
        }
        if (deviceId != null && (deviceService == null || deviceService.getDeviceById(deviceId) == null)) {
            throw new BadRequestException(ERROR_INVALID_DEVICE);
        }

        Map<String, Object> validatedParams = validateParams(request.getParams());
        DiagnosticToolParams.validate(toolId, validatedParams);
        AnalysisContextRequest contextRequest = new AnalysisContextRequest();
        contextRequest.setPreset(stringParam(validatedParams, "preset"));
        contextRequest.setFrom(stringParam(validatedParams, "from"));
        contextRequest.setTo(stringParam(validatedParams, "to"));
        contextRequest.setCompare(stringParam(validatedParams, "compare"));
        contextRequest.setUnit(stringParam(validatedParams, "unit"));
        contextRequest.setDeviceId(deviceId);
        String markerAt = stringParam(validatedParams, "markerAt");
        String markerLabel = stringParam(validatedParams, "markerLabel");
        if (notBlank(markerAt) || notBlank(markerLabel)) {
            contextRequest.setMarker(new AnalysisMarker(markerAt, markerLabel));
        }
        AnalysisContext context = analysisWindow.resolve(contextRequest);

        long effectiveDuration = descriptor.getDefaultDurationSeconds();
        if (validatedParams.containsKey(DURATION_PARAM)) {
            effectiveDuration = parseDuration(validatedParams.get(DURATION_PARAM), descriptor.getMaxDurationSeconds());
            if (DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(toolId)
                    && !DEVICE_ANALYSIS_DURATIONS.contains(effectiveDuration)) {
                throw new BadRequestException(ERROR_INVALID_PARAMS);
            }
        }
        if (DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(toolId) && effectiveDuration > 30L * 60L) {
            throw new BadRequestException(ERROR_INVALID_PARAMS);
        }

        DiagnosticRunOrigin origin = validateOrigin(request.getOrigin());

        synchronized (lock) {
            if (descriptor.getGating() == DiagnosticToolGating.DEVELOPER_MODE && !isDeveloperModeActive()) {
                throw new ForbiddenException(ERROR_INACTIVE);
            }
            Instant now = clock.instant();
            expireDueLocked(now);
            cleanupExpiredLocked(now);
            List<DiagnosticRun> active = activeRunsLocked();

            if (DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(toolId)) {
                for (DiagnosticRun run : active) {
                    if (DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())
                            && deviceId != null && deviceId.equals(run.getDeviceId())) {
                        throw new DiagnosticRunConflictException(ERROR_CONFLICT_DEVICE, run.getId(), "device");
                    }
                }
            }
            if (DiagnosticToolRegistry.MANUAL_RECORDING.equals(toolId)) {
                for (DiagnosticRun run : active) {
                    if (DiagnosticToolRegistry.MANUAL_RECORDING.equals(run.getTool())) {
                        throw new DiagnosticRunConflictException(ERROR_CONFLICT_MANUAL_RECORDING, run.getId(),
                                "manualRecording");
                    }
                }
            }
            if (DiagnosticToolRegistry.PF_DOMAIN_RECORDING.equals(toolId)) {
                for (DiagnosticRun run : active) {
                    if (DiagnosticToolRegistry.PF_DOMAIN_RECORDING.equals(run.getTool())
                            && deviceId != null && deviceId.equals(run.getDeviceId())) {
                        throw new DiagnosticRunConflictException(ERROR_CONFLICT_DEVICE, run.getId(), "device");
                    }
                }
            }
            if (active.size() >= maxConcurrentRuns) {
                String activeId = active.isEmpty() ? null : active.get(0).getId();
                throw new DiagnosticRunConflictException(ERROR_CONFLICT_LIMIT, activeId, "maxConcurrent");
            }

            DiagnosticRun run = new DiagnosticRun();
            run.setId(newRunId());
            run.setTool(toolId);
            run.setState(DiagnosticRunState.PENDING);
            run.setDeviceId(deviceId);
            run.setCreatedAt(now);
            run.setStartedAt(now);
            run.setEndsAt(now.plusSeconds(effectiveDuration));
            run.setMaxDuration(descriptor.getMaxDurationSeconds());
            run.setProgress(new DiagnosticRunProgress(0, 0));
            run.setContext(context);
            run.setOrigin(origin);
            run.setExpiresAt(run.getEndsAt().plusSeconds(runTtlSeconds));
            enrichRunLocked(run);
            DiagnosticToolRunner runner = runners.get(toolId);
            PreparableDiagnosticToolRunner preparableRunner =
                    DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(toolId)
                            && runner instanceof PreparableDiagnosticToolRunner
                            ? (PreparableDiagnosticToolRunner) runner : null;
            if (preparableRunner != null) {
                run.setStartedAt(null);
                store.save(run);
                if (eventRecorder != null) {
                    eventRecorder.onRunPreparing(run);
                }
                Map<String, Object> preparationParams = new LinkedHashMap<>(validatedParams);
                PreparingState preparing = new PreparingState(preparationParams);
                preparingRuns.put(run.getId(), preparing);
                auditLog.started(run, auditActor);
                recordAudit("START", run, auditActor);
                PreparableDiagnosticToolRunner.PreparationControl control =
                        new PreparationControlImpl(run.getId(), auditActor);
                try {
                    preparableRunner.onPrepare(run,
                            Collections.unmodifiableMap(new LinkedHashMap<>(validatedParams)), control);
                } catch (RuntimeException e) {
                    failPreparingLocked(run.getId(), ERROR_FAILED, auditActor);
                    throw e;
                }
                if (run.getState() == DiagnosticRunState.RUNNING) {
                    applyProgress(run);
                    enrichRunLocked(run);
                    store.save(run);
                    return run;
                }
                DiagnosticRun persisted = store.find(run.getId()).orElse(run);
                syncProgressLocked(persisted);
                return persisted;
            }
            transition(run, DiagnosticRunState.RUNNING);

            store.save(run);
            if (eventRecorder != null && DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(toolId)) {
                eventRecorder.onRunStarted(run);
            }
            if (runner != null) {
                try {
                    if (runner instanceof DiagnosticToolRunnerV2) {
                        ((DiagnosticToolRunnerV2) runner).onStartWithParams(run,
                                Collections.unmodifiableMap(validatedParams));
                    } else {
                        runner.onStart(run);
                    }
                } catch (RuntimeException e) {
                    if (e instanceof DiagnosticRunConflictException) {
                        // A tool-level conflict (for example a legacy recording or report
                        // job already active) must not leave a FAILED run behind.
                        store.remove(run.getId());
                        notifyRunRemoved(run.getId());
                        throw e;
                    }
                    log.warn("Diagnostic tool runner failed to start run {}", run.getId());
                    markFailedLocked(run);
                    auditLog.failed(run, auditActor);
                    recordAudit("FAILED", run, auditActor);
                    throw e;
                }
                if (run.getResult() != null) {
                    run.setResultAvailable(true);
                }
                enrichRunLocked(run);
                store.save(run);
            }
            auditLog.started(run, auditActor);
            recordAudit("START", run, auditActor);
            if (DiagnosticToolRegistry.TOR_PROBE.equals(toolId)) {
                auditLog.probe(run, auditActor);
                recordAudit("PROBE", run, auditActor);
            }
            return run;
        }
    }

    /**
     * Preparing is the bounded async capture-arming phase (typically only
     * milliseconds in production; tests/runners may hold it). Its timeout is
     * capped by the configured pre-roll window, which is clamped to at least
     * the 120 s default (values <= 0 use the default; hard cap 600 s).
     */
    private long preparingTimeoutSeconds(long effectiveDuration) {
        long boundedPreRoll = Math.max(1L, preRollSeconds);
        return Math.max(1L, Math.min(effectiveDuration, boundedPreRoll));
    }

    private Instant preparingDeadline(DiagnosticRun run) {
        if (run == null) {
            return null;
        }
        Instant base = run.getCreatedAt() != null ? run.getCreatedAt() : run.getStartedAt();
        if (base == null || run.getEndsAt() == null) {
            return null;
        }
        long duration = Math.max(1L, java.time.Duration.between(base, run.getEndsAt()).getSeconds());
        return base.plusSeconds(preparingTimeoutSeconds(duration));
    }

    private boolean preparingTimedOut(DiagnosticRun run, Instant now) {
        Instant deadline = preparingDeadline(run);
        return deadline != null && !now.isBefore(deadline);
    }

    private void clearPreparingLocked(String runId) {
        PreparingState state = preparingRuns.remove(runId);
        if (state != null) {
            state.settled = true;
        }
    }

    private void completePreparingRunLocked(String runId, Map<String, Object> params,
                                            DiagnosticActor actor) {
        DiagnosticRun run = store.find(runId).orElse(null);
        if (run == null || run.getState() != DiagnosticRunState.PENDING) {
            return;
        }
        Instant now = clock.instant();
        if (run.getEndsAt() != null && !now.isBefore(run.getEndsAt())) {
            clearPreparingLocked(runId);
            expireRunLocked(run, now);
            return;
        }
        if (preparingTimedOut(run, now)) {
            failPreparingRunLocked(run, ERROR_TIMEOUT, now, actor);
            return;
        }
        run.setStartedAt(now);
        transition(run, DiagnosticRunState.RUNNING);
        if (eventRecorder != null && DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            eventRecorder.onRunStarted(run);
        }
        DiagnosticToolRunner runner = runners.get(run.getTool());
        if (runner != null) {
            Map<String, Object> safeParams = params != null
                    ? Collections.unmodifiableMap(new LinkedHashMap<>(params)) : Collections.emptyMap();
            try {
                if (runner instanceof DiagnosticToolRunnerV2) {
                    ((DiagnosticToolRunnerV2) runner).onStartWithParams(run, safeParams);
                } else {
                    runner.onStart(run);
                }
            } catch (RuntimeException e) {
                log.warn("Diagnostic tool runner failed to start run {}", run.getId());
                DiagnosticActor failedActor = actor != null ? actor : DiagnosticActor.system();
                markFailedLocked(run);
                auditLog.failed(run, failedActor);
                recordAudit("FAILED", run, failedActor);
                return;
            }
            if (run.getResult() != null) {
                run.setResultAvailable(true);
            }
        }
        applyProgress(run);
        enrichRunLocked(run);
        store.save(run);
    }

    private void failPreparingLocked(String runId, String errorKey, DiagnosticActor actor) {
        PreparingState state = preparingRuns.remove(runId);
        if (state != null) {
            state.settled = true;
        }
        DiagnosticRun run = store.find(runId).orElse(null);
        if (run == null || run.getState() != DiagnosticRunState.PENDING) {
            return;
        }
        failPreparingRunLocked(run, errorKey, clock.instant(), actor);
    }

    private void failPreparingRunLocked(DiagnosticRun run, String errorKey, Instant now, DiagnosticActor actor) {
        clearPreparingLocked(run.getId());
        markFailedLocked(run, errorKey != null ? errorKey : ERROR_FAILED);
        DiagnosticActor failedActor = actor != null ? actor : DiagnosticActor.system();
        auditLog.failed(run, failedActor);
        recordAudit("FAILED", run, failedActor);
    }

    private final class PreparationControlImpl implements PreparableDiagnosticToolRunner.PreparationControl {
        private final String runId;
        private final DiagnosticActor actor;

        private PreparationControlImpl(String runId, DiagnosticActor actor) {
            this.runId = runId;
            this.actor = actor;
        }

        @Override
        public void complete() {
            synchronized (lock) {
                PreparingState state = preparingRuns.get(runId);
                if (state == null || state.settled) {
                    return;
                }
                state.settled = true;
                preparingRuns.remove(runId);
                completePreparingRunLocked(runId, state.params, actor);
            }
        }

        @Override
        public void fail(String errorKey) {
            synchronized (lock) {
                PreparingState state = preparingRuns.get(runId);
                if (state == null || state.settled) {
                    return;
                }
                state.settled = true;
                preparingRuns.remove(runId);
                DiagnosticRun run = store.find(runId).orElse(null);
                if (run != null && run.getState() == DiagnosticRunState.PENDING) {
                    failPreparingRunLocked(run, errorKey, clock.instant(), actor);
                }
            }
        }
    }

    private void markFailedLocked(DiagnosticRun run) {
        markFailedLocked(run, ERROR_FAILED);
    }

    private void markFailedLocked(DiagnosticRun run, String errorKey) {
        Instant now = clock.instant();
        clearPreparingLocked(run.getId());
        run.setState(DiagnosticRunState.FAILED);
        run.setFinishedAt(now);
        run.setExpiresAt(now.plusSeconds(runTtlSeconds));
        run.setError(errorKey != null ? errorKey : ERROR_FAILED);
        notifyRunFinishing(run, DiagnosticRunState.FAILED, now);
        if (eventRecorder != null) {
            eventRecorder.onRunFinished(run);
        }
        applyProgress(run);
        store.save(run);
    }

    private static final class PreparingState {
        final Map<String, Object> params;
        boolean settled;

        PreparingState(Map<String, Object> params) {
            this.params = params;
        }
    }

    public DiagnosticRun getRun(String id) {
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadForAccessLocked(id, now);
            syncRunnerLocked(run, now);
            syncProgressLocked(run);
            enrichRunLocked(run);
            return run;
        }
    }

    public DiagnosticRunsResponse listRuns(boolean activeOnly, int limit) {
        synchronized (lock) {
            Instant now = clock.instant();
            expireDueLocked(now);
            cleanupExpiredLocked(now);
            List<DiagnosticRun> all = store.findAll();
            pruneStaleIndexLocked(all);
            List<DiagnosticRun> active = new ArrayList<>();
            List<DiagnosticRun> recent = new ArrayList<>();
            for (DiagnosticRun run : all) {
                if (run.getState() == null) {
                    log.warn("Skipping diagnostic run {} with missing state", run.getId());
                    notifyRunRemoved(run.getId());
                    store.remove(run.getId());
                    continue;
                }
                if (!isRunToolAllowed(run)) {
                    continue;
                }
                syncRunnerLocked(run, now);
                syncProgressLocked(run);
                notifyRunAccess(run, now);
                enrichRunLocked(run);
                if (run.getState().isActive()) {
                    active.add(run);
                } else {
                    recent.add(run);
                }
            }
            active.sort(Comparator.comparing(DiagnosticRun::getStartedAt,
                    Comparator.nullsLast(Comparator.naturalOrder())));
            recent.sort(Comparator.comparing(DiagnosticRun::getFinishedAt,
                    Comparator.nullsLast(Comparator.reverseOrder())));
            int safeLimit = limit <= 0 ? DEFAULT_RECENT_LIMIT_INT : Math.min(limit, MAX_RECENT_LIMIT);
            List<DiagnosticRun> limitedRecent = activeOnly
                    ? new ArrayList<>()
                    : new ArrayList<>(recent.subList(0, Math.min(recent.size(), safeLimit)));
            return new DiagnosticRunsResponse(active, limitedRecent);
        }
    }

    public DiagnosticRun endRun(String id, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        DiagnosticRun result;
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadForAccessLocked(id, now);
            if (run.getState() == DiagnosticRunState.COMPLETED) {
                syncProgressLocked(run);
                enrichRunLocked(run);
                return run;
            }
            if (run.getState() != DiagnosticRunState.RUNNING
                    && run.getState() != DiagnosticRunState.PENDING) {
                throw new ConflictException(ERROR_INVALID_STATE);
            }
            clearPreparingLocked(run.getId());
            transition(run, DiagnosticRunState.COMPLETED);
            run.setFinishedAt(now);
            run.setExpiresAt(now.plusSeconds(runTtlSeconds));
            notifyRunFinishing(run, DiagnosticRunState.COMPLETED, now);
            if (eventRecorder != null) {
                eventRecorder.onRunFinished(run);
            }
            applyProgress(run);
            store.save(run);
            invokeRunner("end", run, runner -> runner.onEnd(run));
            if (run.getResult() != null) {
                run.setResultAvailable(true);
            }
            enrichRunLocked(run);
            store.save(run);
            auditLog.completed(run, auditActor);
            recordAudit("END", run, auditActor);
            result = run;
        }
        flushEventsOutsideLock();
        return result;
    }

    public DiagnosticRun cancelRun(String id, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        DiagnosticRun result;
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadForAccessLocked(id, now);
            if (run.getState() == DiagnosticRunState.CANCELLED) {
                syncProgressLocked(run);
                enrichRunLocked(run);
                return run;
            }
            if (!run.getState().isActive()) {
                throw new ConflictException(ERROR_INVALID_STATE);
            }
            clearPreparingLocked(run.getId());
            transition(run, DiagnosticRunState.CANCELLED);
            run.setFinishedAt(now);
            run.setExpiresAt(now.plusSeconds(runTtlSeconds));
            notifyRunFinishing(run, DiagnosticRunState.CANCELLED, now);
            if (eventRecorder != null) {
                eventRecorder.onRunFinished(run);
            }
            applyProgress(run);
            store.save(run);
            invokeRunner("cancel", run, runner -> runner.onCancel(run));
            if (run.getResult() != null) {
                run.setResultAvailable(true);
            }
            enrichRunLocked(run);
            store.save(run);
            auditLog.cancelled(run, auditActor);
            recordAudit("CANCEL", run, auditActor);
            result = run;
        }
        flushEventsOutsideLock();
        return result;
    }

    /**
     * Records a content-free RETURN audit entry when the admin UI navigates
     * back to the origin saved on the run. Does not mutate the run itself.
     */
    public DiagnosticRun recordReturn(String id, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadForAccessLocked(id, now);
            syncRunnerLocked(run, now);
            enrichRunLocked(run);
            auditLog.returned(run, auditActor);
            recordAudit("RETURN", run, auditActor);
            return run;
        }
    }

    /**
     * Asynchronous tool completion callback (system actor). Only active runs
     * transition to COMPLETED; for already finished/cancelled/expired runs the
     * partial result is attached without changing the terminal state.
     */
    public DiagnosticRun completeRunAsync(String id, Map<String, Object> result, Map<String, String> links) {
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = findForAsyncCallbackLocked(id, now);
            if (run == null) {
                return null;
            }
            if (run.getState().isActive()) {
                transitionActive(run, DiagnosticRunState.COMPLETED);
                run.setFinishedAt(now);
                run.setExpiresAt(now.plusSeconds(runTtlSeconds));
                applyResultLocked(run, result, links);
                notifyRunFinishing(run, DiagnosticRunState.COMPLETED, now);
                if (eventRecorder != null) {
                    eventRecorder.onRunFinished(run);
                }
                applyProgress(run);
                enrichRunLocked(run);
                store.save(run);
                auditLog.completed(run, DiagnosticActor.system());
                recordAudit("END", run, DiagnosticActor.system());
            } else {
                applyResultLocked(run, result, links);
                enrichRunLocked(run);
                store.save(run);
            }
            return run;
        }
    }

    /**
     * Asynchronous tool failure callback (system actor). Only active runs
     * transition to FAILED; terminal runs keep their state and attach partial
     * result metadata if present.
     */
    public DiagnosticRun failRunAsync(String id, String errorKey, Map<String, Object> result,
                                      Map<String, String> links) {
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = findForAsyncCallbackLocked(id, now);
            if (run == null) {
                return null;
            }
            if (run.getState().isActive()) {
                transitionActive(run, DiagnosticRunState.FAILED);
                run.setFinishedAt(now);
                run.setExpiresAt(now.plusSeconds(runTtlSeconds));
                run.setError(errorKey != null ? errorKey : ERROR_FAILED);
                applyResultLocked(run, result, links);
                notifyRunFinishing(run, DiagnosticRunState.FAILED, now);
                if (eventRecorder != null) {
                    eventRecorder.onRunFinished(run);
                }
                applyProgress(run);
                enrichRunLocked(run);
                store.save(run);
                auditLog.failed(run, DiagnosticActor.system());
                recordAudit("FAILED", run, DiagnosticActor.system());
            } else {
                applyResultLocked(run, result, links);
                enrichRunLocked(run);
                store.save(run);
            }
            return run;
        }
    }

    /**
     * Attaches (or merges) partial result metadata to an already ended,
     * cancelled or expired run without changing its state or timestamps.
     */
    public DiagnosticRun attachResultToFinishedRun(String id, Map<String, Object> result,
                                                    Map<String, String> links) {
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = findForAsyncCallbackLocked(id, now);
            if (run == null) {
                return null;
            }
            if (result != null || links != null) {
                applyResultLocked(run, result, links);
                enrichRunLocked(run);
                store.save(run);
            }
            return run;
        }
    }

    private DiagnosticRun findForAsyncCallbackLocked(String id, Instant now) {
        try {
            return loadOrThrow(id, now);
        } catch (NotFoundException e) {
            return null;
        }
    }

    private void applyResultLocked(DiagnosticRun run, Map<String, Object> result, Map<String, String> links) {
        if (result != null) {
            Map<String, Object> merged = new LinkedHashMap<>();
            if (run.getResult() != null) {
                merged.putAll(run.getResult());
            }
            merged.putAll(result);
            run.setResult(merged);
            run.setResultAvailable(true);
        }
        if (links != null) {
            Map<String, String> mergedLinks = new LinkedHashMap<>();
            if (run.getResultLinks() != null) {
                mergedLinks.putAll(run.getResultLinks());
            }
            mergedLinks.putAll(links);
            run.setResultLinks(mergedLinks);
        }
    }

    private void transitionActive(DiagnosticRun run, DiagnosticRunState next) {
        if (run.getState() == DiagnosticRunState.PENDING) {
            transition(run, DiagnosticRunState.RUNNING);
        }
        if (next != null && next.isTerminal()) {
            clearPreparingLocked(run.getId());
        }
        transition(run, next);
    }

    private void syncRunnerLocked(DiagnosticRun run, Instant now) {
        if (run == null || run.getState() == null || !run.getState().isActive()) {
            return;
        }
        DiagnosticToolRunner runner = runners.get(run.getTool());
        if (!(runner instanceof DiagnosticToolRunnerV2)) {
            return;
        }
        try {
            ((DiagnosticToolRunnerV2) runner).onSync(run, new SyncControl(run, now));
        } catch (RuntimeException e) {
            log.warn("Diagnostic tool runner sync failed for run {}", run.getId());
        }
    }

    private void syncActiveRunsLocked(Instant now) {
        for (DiagnosticRun run : store.findAll()) {
            if (run.getState() != null && run.getState().isActive()) {
                syncRunnerLocked(run, now);
            }
        }
    }

    private void enrichRunLocked(DiagnosticRun run) {
        if (run == null) {
            return;
        }
        registry.find(run.getTool()).ifPresent(descriptor -> {
            run.setToolNameKey(descriptor.getNameKey());
            run.setToolDescriptionKey(descriptor.getDescriptionKey());
            run.setResultType(descriptor.getResultType());
            run.setAvailability(descriptor.getAvailability());
            run.setAvailabilityReason(descriptor.getAvailabilityReason());
            run.setEndSupported(descriptor.isEndSupported());
            run.setCancelSupported(descriptor.isCancelSupported());
            run.setAbortSupported(descriptor.isAbortSupported());
            run.setRunsUntilDisabled(descriptor.isRunsUntilDisabled());
        });
        if (DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool()) && run.getId() != null) {
            Map<String, String> links = new LinkedHashMap<>();
            links.put("timeline", API_BASE + "/runs/" + run.getId() + "/timeline");
            links.put("summary", API_BASE + "/runs/" + run.getId() + "/summary");
            links.put("comparison", API_BASE + "/runs/" + run.getId() + "/comparison");
            links.put("events", API_BASE + "/runs/" + run.getId() + "/events");
            links.put("markers", API_BASE + "/runs/" + run.getId() + "/markers");
            links.put("download", API_BASE + "/runs/" + run.getId() + "/download");
            links.put("exceptions", API_BASE + "/runs/" + run.getId() + "/exceptions");
            run.setResultLinks(links);
        }
        run.setResultAvailable(run.getResult() != null);
    }

    private final class SyncControl implements DiagnosticRunControl {
        private final DiagnosticRun run;
        private final Instant now;

        private SyncControl(DiagnosticRun run, Instant now) {
            this.run = run;
            this.now = now;
        }

        private boolean active() {
            return run.getState() != null && run.getState().isActive();
        }

        @Override
        public void complete(Map<String, Object> result, Map<String, String> links) {
            if (!active()) {
                return;
            }
            transitionActive(run, DiagnosticRunState.COMPLETED);
            run.setFinishedAt(now);
            run.setExpiresAt(now.plusSeconds(runTtlSeconds));
            applyResultLocked(run, result, links);
            finishTransition();
            auditLog.completed(run, DiagnosticActor.system());
            recordAudit("END", run, DiagnosticActor.system());
        }

        @Override
        public void fail(String errorKey, Map<String, Object> result, Map<String, String> links) {
            if (!active()) {
                return;
            }
            transitionActive(run, DiagnosticRunState.FAILED);
            run.setFinishedAt(now);
            run.setExpiresAt(now.plusSeconds(runTtlSeconds));
            run.setError(errorKey != null ? errorKey : ERROR_FAILED);
            applyResultLocked(run, result, links);
            finishTransition();
            auditLog.failed(run, DiagnosticActor.system());
            recordAudit("FAILED", run, DiagnosticActor.system());
        }

        @Override
        public void cancel(Map<String, Object> result, Map<String, String> links) {
            if (!active()) {
                return;
            }
            transitionActive(run, DiagnosticRunState.CANCELLED);
            run.setFinishedAt(now);
            run.setExpiresAt(now.plusSeconds(runTtlSeconds));
            applyResultLocked(run, result, links);
            finishTransition();
            auditLog.cancelled(run, DiagnosticActor.system());
            recordAudit("CANCEL", run, DiagnosticActor.system());
        }

        @Override
        public void expire(Map<String, Object> result, Map<String, String> links) {
            if (!active()) {
                return;
            }
            Instant finished = run.getEndsAt() != null && run.getEndsAt().isBefore(now) ? run.getEndsAt() : now;
            transitionActive(run, DiagnosticRunState.EXPIRED);
            run.setFinishedAt(finished);
            run.setExpiresAt(finished.plusSeconds(runTtlSeconds));
            applyResultLocked(run, result, links);
            finishTransition();
            auditLog.expired(run, DiagnosticActor.system());
            recordAudit("EXPIRE", run, DiagnosticActor.system());
        }

        @Override
        public void updateResult(Map<String, Object> result, Map<String, String> links) {
            if (!active() || (result == null && links == null)) {
                return;
            }
            applyResultLocked(run, result, links);
            enrichRunLocked(run);
            store.save(run);
        }

        private void finishTransition() {
            notifyRunFinishing(run, run.getState(), now);
            if (eventRecorder != null) {
                eventRecorder.onRunFinished(run);
            }
            applyProgress(run);
            enrichRunLocked(run);
            store.save(run);
        }
    }

    public DiagnosticMarkersResponse addMarker(String id, DiagnosticMarkerRequest request, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        DiagnosticRun run;
        DiagnosticRunMarker marker;
        List<DiagnosticRunMarker> markers;
        boolean activeMarkerRecorded = false;
        synchronized (lock) {
            Instant now = clock.instant();
            run = loadForAccessLocked(id, now);
            DiagnosticMarkerRequest markerRequest = request != null ? request : new DiagnosticMarkerRequest();
            long preRoll = DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool()) ? preRollSeconds : 0L;
            Instant anchor = run.getStartedAt() != null ? run.getStartedAt()
                    : run.getCreatedAt() != null ? run.getCreatedAt() : now;
            Instant earliest = anchor.minusSeconds(preRoll);
            Instant latest;
            if (run.getState().isActive()) {
                latest = now;
            } else if (run.getFinishedAt() != null) {
                latest = run.getFinishedAt();
            } else if (run.getEndsAt() != null && run.getEndsAt().isBefore(now)) {
                latest = run.getEndsAt();
            } else {
                latest = now;
            }
            if (latest.isBefore(earliest)) {
                latest = earliest;
            }
            Instant at;
            if (notBlank(markerRequest.getAt())) {
                at = parseMarkerInstant(markerRequest.getAt());
            } else {
                at = latest;
            }
            if (at.isBefore(earliest) || at.isAfter(latest)) {
                throw new BadRequestException(ERROR_INVALID_MARKER);
            }
            String label = validateMarkerLabel(markerRequest.getLabel());
            if (store.markerCount(run.getId()) >= maxMarkers) {
                throw new ConflictException(ERROR_MARKER_LIMIT);
            }
            marker = new DiagnosticRunMarker(newMarkerId(), at, label, now);
            store.addMarker(run.getId(), marker, maxMarkers, run.getExpiresAt());
            if (eventRecorder != null && DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                // Record the marker while holding the service lock so concurrent
                // end/expiry cannot snapshot the event ring before the marker is appended.
                activeMarkerRecorded = eventRecorder.recordPlaybackMarkerForActiveRun(run, marker);
            }
            auditLog.marker(run, auditActor);
            recordAudit("MARKER", run, auditActor);
            markers = markersWithReference(run);
        }
        if (!activeMarkerRecorded && eventRecorder != null
                && DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            eventRecorder.recordPlaybackMarker(run, marker);
        }
        synchronized (lock) {
            DiagnosticRun refreshed = loadForAccessLocked(id, clock.instant());
            syncProgressLocked(refreshed);
            return new DiagnosticMarkersResponse(refreshed, markers);
        }
    }

    public DiagnosticMarkersResponse listMarkers(String id) {
        synchronized (lock) {
            DiagnosticRun run = loadForAccessLocked(id, clock.instant());
            syncProgressLocked(run);
            return new DiagnosticMarkersResponse(run, markersWithReference(run));
        }
    }

    /**
     * Manually deletes a retained run and all its analysis sub-keys (events,
     * markers), deactivates any in-memory device-analysis exception and
     * records a content-free DELETE audit.
     */
    public void deleteRun(String id, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadForAccessLocked(id, now);
            if (!DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                // Manual "Analyse löschen" is restricted to retained device-analysis results;
                // other tools keep their own end/cancel lifecycle and runner cleanup.
                throw new BadRequestException(ERROR_INVALID_TOOL);
            }
            if (run.getState() != null && run.getState().isActive()) {
                // Deleting an active device analysis performs a proper cancel/cleanup first
                // (stops capture, ends exception, invokes runner cancel) before removal.
                clearPreparingLocked(run.getId());
                transition(run, DiagnosticRunState.CANCELLED);
                run.setFinishedAt(now);
                run.setExpiresAt(now.plusSeconds(runTtlSeconds));
                notifyRunFinishing(run, DiagnosticRunState.CANCELLED, now);
                if (eventRecorder != null) {
                    eventRecorder.onRunFinished(run);
                }
                invokeRunner("cancel", run, runner -> runner.onCancel(run));
                auditLog.cancelled(run, auditActor);
                recordAudit("CANCEL", run, auditActor);
                applyProgress(run);
                store.save(run);
            }
            auditLog.deleted(run, auditActor);
            recordAudit("DELETE", run, auditActor);
            notifyRunRemoved(run.getId());
            store.remove(run.getId());
        }
    }

    public DiagnosticMarkersResponse renameMarker(String id, String markerId, String label, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadForAccessLocked(id, now);
            String normalizedMarkerId = normalizeMarkerId(markerId);
            String validatedLabel = validateMarkerLabel(label);
            if (!store.updateMarkerLabel(run.getId(), normalizedMarkerId, validatedLabel, run.getExpiresAt())) {
                throw new NotFoundException(ERROR_NOT_FOUND);
            }
            syncProgressLocked(run);
            auditLog.markerRenamed(run, auditActor);
            recordAudit("MARKER_RENAME", run, auditActor);
            return new DiagnosticMarkersResponse(run, markersWithReference(run));
        }
    }

    public DiagnosticMarkersResponse removeMarker(String id, String markerId, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadForAccessLocked(id, now);
            String normalizedMarkerId = normalizeMarkerId(markerId);
            if (!store.removeMarker(run.getId(), normalizedMarkerId, run.getExpiresAt())) {
                throw new NotFoundException(ERROR_NOT_FOUND);
            }
            if (normalizedMarkerId.equals(run.getReferenceMarkerId())) {
                run.setReferenceMarkerId(null);
                store.save(run);
            }
            syncProgressLocked(run);
            auditLog.markerRemoved(run, auditActor);
            recordAudit("MARKER_REMOVE", run, auditActor);
            return new DiagnosticMarkersResponse(run, markersWithReference(run));
        }
    }

    public DiagnosticMarkersResponse setReferenceMarker(String id, String markerId, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadForAccessLocked(id, now);
            String normalizedMarkerId = normalizeMarkerId(markerId);
            boolean exists = store.listMarkers(run.getId()).stream()
                    .anyMatch(marker -> normalizedMarkerId.equals(marker.getId()));
            if (!exists) {
                throw new NotFoundException(ERROR_NOT_FOUND);
            }
            run.setReferenceMarkerId(normalizedMarkerId);
            store.save(run);
            syncProgressLocked(run);
            auditLog.markerReference(run, auditActor);
            recordAudit("MARKER_REFERENCE", run, auditActor);
            return new DiagnosticMarkersResponse(run, markersWithReference(run));
        }
    }

    public List<DiagnosticRunMarker> markersWithReference(DiagnosticRun run) {
        List<DiagnosticRunMarker> markers = store.listMarkers(run.getId());
        DiagnosticRunMarker reference = resolveReferenceMarker(run, markers);
        String referenceId = reference != null ? reference.getId() : null;
        for (DiagnosticRunMarker marker : markers) {
            marker.setReference(referenceId != null && referenceId.equals(marker.getId()));
        }
        return markers;
    }

    public DiagnosticRunMarker resolveReferenceMarker(DiagnosticRun run, List<DiagnosticRunMarker> markers) {
        if (markers == null || markers.isEmpty()) {
            return null;
        }
        if (run != null && run.getReferenceMarkerId() != null) {
            for (DiagnosticRunMarker marker : markers) {
                if (run.getReferenceMarkerId().equals(marker.getId())) {
                    return marker;
                }
            }
        }
        return markers.get(0);
    }

    private static String normalizeMarkerId(String markerId) {
        if (markerId == null) {
            throw new NotFoundException(ERROR_NOT_FOUND);
        }
        String trimmed = markerId.trim();
        if (!trimmed.matches("marker-[0-9a-f]{16}")) {
            throw new NotFoundException(ERROR_NOT_FOUND);
        }
        return trimmed;
    }

    public DiagnosticEventsResponse listEvents(String id, DiagnosticEventQuery query) {
        DiagnosticRun run;
        boolean activeCapture;
        synchronized (lock) {
            run = loadForAccessLocked(id, clock.instant());
            syncProgressLocked(run);
            activeCapture = eventRecorder != null && eventRecorder.isRunActive(run.getId());
        }
        if (!activeCapture) {
            // Active runs are served from the in-memory ring; only finished or
            // expired runs need to wait for persisted event writes.
            flushEventsOutsideLock();
        }
        boolean finishedDuringRead = false;
        synchronized (lock) {
            run = loadForAccessLocked(id, clock.instant());
            syncProgressLocked(run);
            if (activeCapture && eventRecorder != null && !eventRecorder.isRunActive(run.getId())) {
                finishedDuringRead = true;
            } else {
                return buildEventsResponse(run, query);
            }
        }
        if (finishedDuringRead) {
            flushEventsOutsideLock();
            synchronized (lock) {
                run = loadForAccessLocked(id, clock.instant());
                syncProgressLocked(run);
                return buildEventsResponse(run, query);
            }
        }
        return buildEventsResponse(run, query);
    }

    private DiagnosticEventsResponse buildEventsResponse(DiagnosticRun run, DiagnosticEventQuery query) {
        DiagnosticEventQuery effective = query != null
                ? query : new DiagnosticEventQuery(0L, null, null, DiagnosticEventQuery.DEFAULT_LIMIT);
        DeviceEventQueryResult result;
        if (eventRecorder != null) {
            result = eventRecorder.queryEvents(run, effective.getAfterSeq(), effective.getStage(),
                    effective.getDomain(), effective.getLimit());
        } else {
            boolean deviceAnalysis = DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool());
            DeviceEventInstrumentationRegistry registrySnapshot = instrumentationRegistry;
            Set<DeviceEventStage> instrumentedStages = registrySnapshot != null
                    ? registrySnapshot.instrumentedStages(clock.instant())
                    : Collections.emptySet();
            result = new DeviceEventQueryResult(Collections.emptyList(),
                    deviceAnalysis
                            ? DeviceEventRecorder.availabilityFor(0, Collections.emptySet(), instrumentedStages)
                            : Collections.emptyList(),
                    null, false, 0);
        }
        return new DiagnosticEventsResponse(run.getId(), run.getContext(), result);
    }

    private void flushEventsOutsideLock() {
        if (eventRecorder != null) {
            eventRecorder.flush();
        }
    }

    public DiagnosticAuditResponse listAudit(int limit) {
        synchronized (lock) {
            if (!isDeveloperModeActive()) {
                throw new ForbiddenException(ERROR_INACTIVE);
            }
            int safeLimit = limit <= 0 ? DEFAULT_AUDIT_LIMIT : Math.min(limit, MAX_AUDIT_LIMIT);
            if (auditStore == null) {
                return new DiagnosticAuditResponse(new ArrayList<>());
            }
            return new DiagnosticAuditResponse(auditStore.list(safeLimit));
        }
    }

    public void runMaintenance() {
        synchronized (lock) {
            Instant now = clock.instant();
            expireDueLocked(now);
            if (deviceAnalysisHook != null) {
                deviceAnalysisHook.onMaintenance(now);
            }
            syncActiveRunsLocked(now);
            cleanupExpiredLocked(now);
        }
    }

    public void recoverInterruptedRuns() {
        synchronized (lock) {
            Instant now = clock.instant();
            preparingRuns.clear();
            if (eventRecorder != null) {
                eventRecorder.clearAll();
            }
            notifyAllCleared();
            List<DiagnosticRun> all = store.findAll();
            for (DiagnosticRun run : all) {
                if (run.getState() == null) {
                    log.warn("Removing corrupt diagnostic run {} with missing state", run.getId());
                    notifyRunRemoved(run.getId());
                    store.remove(run.getId());
                    continue;
                }
                if (run.getState().isActive()) {
                    transition(run, DiagnosticRunState.INTERRUPTED);
                    run.setFinishedAt(now);
                    run.setExpiresAt(now.plusSeconds(runTtlSeconds));
                    run.setError(ERROR_INTERRUPTED);
                    notifyRunFinishing(run, DiagnosticRunState.INTERRUPTED, now);
                    if (eventRecorder != null) {
                        eventRecorder.onRunFinished(run);
                    }
                    invokeRunner("interrupt", run, runner -> runner.onInterrupt(run));
                    enrichRunLocked(run);
                    store.save(run);
                    auditLog.interrupted(run, DiagnosticActor.system());
                    recordAudit("INTERRUPT", run, DiagnosticActor.system());
                }
            }
            cleanupExpiredLocked(now);
            pruneStaleIndexLocked(store.findAll());
            store.purgeOrphanRunSubKeys();
        }
    }

    public void onDeveloperModeDeactivated() {
        synchronized (lock) {
            Instant now = clock.instant();
            preparingRuns.clear();
            List<DiagnosticRun> all = store.findAll();
            for (DiagnosticRun run : all) {
                if (run.getState() != null && run.getState().isActive()) {
                    transition(run, DiagnosticRunState.CANCELLED);
                    run.setFinishedAt(now);
                    run.setExpiresAt(now.plusSeconds(runTtlSeconds));
                    notifyRunFinishing(run, DiagnosticRunState.CANCELLED, now);
                    store.save(run);
                    invokeRunner("cancel", run, runner -> runner.onCancel(run));
                    auditLog.cancelled(run, DiagnosticActor.system());
                    recordAudit("CANCEL", run, DiagnosticActor.system());
                }
            }
            if (eventRecorder != null) {
                eventRecorder.clearAll();
            }
            notifyAllCleared();
            store.deleteAll();
            if (auditStore != null) {
                auditStore.clear();
            }
        }
    }

    public void clearAllRuns() {
        synchronized (lock) {
            preparingRuns.clear();
            if (eventRecorder != null) {
                eventRecorder.clearAll();
            }
            notifyAllCleared();
            store.deleteAll();
            if (auditStore != null) {
                auditStore.clear();
            }
        }
    }

    public static boolean isValidOriginView(String view) {
        if (view == null) {
            return false;
        }
        String trimmed = view.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_VIEW_LENGTH) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-' || c == ':' || c == '/';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    private DiagnosticRunOrigin validateOrigin(DiagnosticRunOrigin origin) {
        if (origin == null) {
            return null;
        }
        if (!isValidOriginView(origin.getView())) {
            throw new BadRequestException(ERROR_INVALID_ORIGIN);
        }
        String url = origin.getUrl();
        if (url != null && !url.trim().isEmpty()) {
            url = url.trim();
            ReturnToValidator.validate(url);
            validateOriginQuery(url);
        } else {
            url = null;
        }
        return new DiagnosticRunOrigin(origin.getView().trim(), url);
    }

    private static void validateOriginQuery(String url) {
        int queryStart = url.indexOf('?');
        if (queryStart < 0) {
            return;
        }
        String query = url.substring(queryStart + 1);
        int fragment = query.indexOf('#');
        if (fragment >= 0) {
            query = query.substring(0, fragment);
        }
        if (query.isEmpty()) {
            return;
        }
        for (String pair : query.split("&", -1)) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String rawKey = equals >= 0 ? pair.substring(0, equals) : pair;
            String key = decodeOriginPart(rawKey);
            if (!ALLOWED_ORIGIN_QUERY_KEYS.contains(key)) {
                throw new BadRequestException(ERROR_INVALID_ORIGIN);
            }
            String value = decodeOriginPart(equals >= 0 ? pair.substring(equals + 1) : "");
            validateOriginQueryValue(key, value);
        }
    }

    private static String decodeOriginPart(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(ERROR_INVALID_ORIGIN, e);
        }
    }

    private static void validateOriginQueryValue(String key, String value) {
        switch (key) {
            case "preset":
                if (notBlank(value) && !AnalysisWindow.PRESETS.contains(value)) {
                    throw new BadRequestException(ERROR_INVALID_ORIGIN);
                }
                break;
            case "compare":
                if (notBlank(value) && !AnalysisWindow.COMPARE_MODES.contains(value)) {
                    throw new BadRequestException(ERROR_INVALID_ORIGIN);
                }
                break;
            case "unit":
                if (notBlank(value) && !AnalysisWindow.UNITS.contains(value)) {
                    throw new BadRequestException(ERROR_INVALID_ORIGIN);
                }
                break;
            case "deviceId":
                if (notBlank(value) && !"all".equalsIgnoreCase(value)
                        && (value.length() > AnalysisWindow.MAX_DEVICE_ID_LENGTH
                        || !value.matches("[A-Za-z0-9:._-]+"))) {
                    throw new BadRequestException(ERROR_INVALID_ORIGIN);
                }
                break;
            case "from":
            case "to":
            case "markerAt":
                if (notBlank(value)) {
                    parseOriginInstant(value);
                }
                break;
            case "markerLabel":
                if (value != null) {
                    if (value.trim().length() > AnalysisWindow.MAX_MARKER_LABEL_LENGTH
                            || containsControlCharacters(value)) {
                        throw new BadRequestException(ERROR_INVALID_ORIGIN);
                    }
                }
                break;
            case "returnTo":
            case "origin":
                if (notBlank(value)) {
                    ReturnToValidator.validate(value);
                }
                break;
            default:
                if (value != null && (value.length() > MAX_VIEW_LENGTH
                        || !value.matches("[A-Za-z0-9:._/-]*"))) {
                    throw new BadRequestException(ERROR_INVALID_ORIGIN);
                }
                break;
        }
    }

    private static void parseOriginInstant(String value) {
        String trimmed = value.trim();
        try {
            Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            try {
                OffsetDateTime.parse(trimmed);
            } catch (DateTimeParseException e) {
                throw new BadRequestException(ERROR_INVALID_ORIGIN, e);
            }
        }
    }

    private static boolean containsControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> validateParams(Map<String, Object> params) {
        Map<String, Object> result = new HashMap<>();
        if (params == null) {
            return result;
        }
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            String key = entry.getKey();
            boolean toolParam = DiagnosticToolParams.TOOL_PARAM_KEYS.contains(key);
            if (key == null || !(ALLOWED_CONTEXT_PARAMS.contains(key) || DURATION_PARAM.equals(key) || toolParam)) {
                throw new BadRequestException(ERROR_INVALID_PARAMS);
            }
            Object value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (DURATION_PARAM.equals(key) || DiagnosticToolParams.SIZE_LIMIT.equals(key)) {
                if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
                    result.put(key, value);
                } else if (value instanceof String) {
                    result.put(key, value);
                } else {
                    throw new BadRequestException(ERROR_INVALID_PARAMS);
                }
            } else if (DiagnosticToolParams.CONFIRM.equals(key)) {
                if (value instanceof Boolean) {
                    result.put(key, value);
                } else {
                    throw new BadRequestException(ERROR_INVALID_PARAMS);
                }
            } else {
                if (!(value instanceof String)) {
                    throw new BadRequestException(ERROR_INVALID_PARAMS);
                }
                String text = ((String) value).trim();
                if (!text.isEmpty()) {
                    result.put(key, text);
                }
            }
        }
        return result;
    }

    private long parseDuration(Object value, long maxDurationSeconds) {
        long duration;
        try {
            if (value instanceof Number) {
                duration = ((Number) value).longValue();
            } else {
                duration = Long.parseLong(String.valueOf(value).trim());
            }
        } catch (NumberFormatException e) {
            throw new BadRequestException(ERROR_INVALID_PARAMS, e);
        }
        if (duration < 1 || duration > maxDurationSeconds) {
            throw new BadRequestException(ERROR_INVALID_PARAMS);
        }
        return duration;
    }

    private static String stringParam(Map<String, Object> params, String key) {
        Object value = params.get(key);
        return value instanceof String ? (String) value : null;
    }

    private DiagnosticRun loadOrThrow(String id, Instant now) {
        if (id == null) {
            throw new NotFoundException(ERROR_NOT_FOUND);
        }
        String normalizedId = id.trim();
        if (!RUN_ID_PATTERN.matcher(normalizedId).matches()) {
            throw new NotFoundException(ERROR_NOT_FOUND);
        }
        DiagnosticRun run = store.find(normalizedId)
                .orElseThrow(() -> new NotFoundException(ERROR_NOT_FOUND));
        if (run.getState() == null) {
            log.warn("Removing corrupt diagnostic run {} with missing state", normalizedId);
            notifyRunRemoved(normalizedId);
            store.remove(normalizedId);
            throw new NotFoundException(ERROR_NOT_FOUND);
        }
        if (run.getExpiresAt() != null && !now.isBefore(run.getExpiresAt())) {
            notifyRunRemoved(normalizedId);
            store.remove(normalizedId);
            throw new NotFoundException(ERROR_NOT_FOUND);
        }
        return run;
    }

    private DiagnosticRun loadForAccessLocked(String id, Instant now) {
        DiagnosticRun run = loadOrThrow(id, now);
        if (run.getState() == DiagnosticRunState.PENDING && preparingTimedOut(run, now)) {
            failPreparingRunLocked(run, ERROR_TIMEOUT, now, DiagnosticActor.system());
        } else if (run.getState().isActive() && run.getEndsAt() != null && !now.isBefore(run.getEndsAt())) {
            expireRunLocked(run, now);
        }
        assertToolAllowed(run);
        notifyRunAccess(run, now);
        enrichRunLocked(run);
        return run;
    }

    private void notifyRunAccess(DiagnosticRun run, Instant now) {
        DeviceAnalysisHook hook = deviceAnalysisHook;
        if (hook != null && run != null && DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            hook.onRunAccess(run, now);
        }
    }

    private void notifyRunFinishing(DiagnosticRun run, DiagnosticRunState state, Instant now) {
        DeviceAnalysisHook hook = deviceAnalysisHook;
        if (hook != null && run != null && DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            hook.onRunFinishing(run, state, now);
        }
    }

    private void notifyAllCleared() {
        DeviceAnalysisHook hook = deviceAnalysisHook;
        if (hook != null) {
            hook.onAllCleared();
        }
    }

    private void invokeRunner(String action, DiagnosticRun run, Consumer<DiagnosticToolRunner> callback) {
        DiagnosticToolRunner runner = runners.get(run.getTool());
        if (runner == null) {
            return;
        }
        try {
            callback.accept(runner);
        } catch (RuntimeException e) {
            log.warn("Diagnostic tool runner callback {} failed for run {}", action, run.getId());
        }
    }

    private List<DiagnosticRun> activeRunsLocked() {
        List<DiagnosticRun> active = new ArrayList<>();
        for (DiagnosticRun run : store.findAll()) {
            if (run.getState() != null && run.getState().isActive()) {
                active.add(run);
            }
        }
        active.sort(Comparator.comparing(DiagnosticRun::getStartedAt,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return active;
    }

    private void expireDueLocked(Instant now) {
        for (DiagnosticRun run : store.findAll()) {
            if (run.getState() == DiagnosticRunState.PENDING && preparingTimedOut(run, now)) {
                failPreparingRunLocked(run, ERROR_TIMEOUT, now, DiagnosticActor.system());
                continue;
            }
            if (run.getState() != null && run.getState().isActive()
                    && run.getEndsAt() != null && !now.isBefore(run.getEndsAt())) {
                expireRunLocked(run, now);
            }
        }
    }

    private void expireRunLocked(DiagnosticRun run, Instant now) {
        Instant endsAt = run.getEndsAt() != null && run.getEndsAt().isBefore(now) ? run.getEndsAt() : now;
        clearPreparingLocked(run.getId());
        transition(run, DiagnosticRunState.EXPIRED);
        run.setFinishedAt(endsAt);
        run.setExpiresAt(endsAt.plusSeconds(runTtlSeconds));
        notifyRunFinishing(run, DiagnosticRunState.EXPIRED, now);
        if (eventRecorder != null) {
            eventRecorder.onRunFinished(run);
        }
        applyProgress(run);
        store.save(run);
        invokeRunner("expire", run, runner -> runner.onExpire(run));
        if (run.getResult() != null) {
            run.setResultAvailable(true);
        }
        enrichRunLocked(run);
        store.save(run);
        auditLog.expired(run, DiagnosticActor.system());
        recordAudit("EXPIRE", run, DiagnosticActor.system());
    }

    private void cleanupExpiredLocked(Instant now) {
        List<DiagnosticRun> all = store.findAll();
        Set<String> existing = new HashSet<>();
        for (DiagnosticRun run : all) {
            existing.add(run.getId());
            if (run.getExpiresAt() != null && !now.isBefore(run.getExpiresAt())) {
                notifyRunRemoved(run.getId());
                store.remove(run.getId());
                existing.remove(run.getId());
            }
        }
        for (String indexedId : store.getIndexedIds()) {
            if (!existing.contains(indexedId)) {
                store.removeIndexEntry(indexedId);
            }
        }
    }

    private void applyProgress(DiagnosticRun run) {
        if (eventRecorder == null || run == null || run.getId() == null) {
            return;
        }
        DiagnosticRunProgress progress = eventRecorder.getProgress(run.getId());
        if (progress != null) {
            run.setProgress(progress);
        }
    }

    private void syncProgressLocked(DiagnosticRun run) {
        if (eventRecorder == null || run == null || run.getId() == null) {
            return;
        }
        DiagnosticRunProgress progress = eventRecorder.getProgress(run.getId());
        if (progress == null) {
            return;
        }
        DiagnosticRunProgress current = run.getProgress();
        if (current == null
                || current.getEvents() != progress.getEvents()
                || current.getDropped() != progress.getDropped()) {
            run.setProgress(progress);
            if (run.getExpiresAt() != null) {
                store.save(run);
            }
        }
    }

    private void notifyRunRemoved(String runId) {
        if (runId != null) {
            clearPreparingLocked(runId);
        }
        if (eventRecorder != null && runId != null) {
            eventRecorder.onRunRemoved(runId);
        }
        DeviceAnalysisHook hook = deviceAnalysisHook;
        if (hook != null && runId != null) {
            hook.onRunRemoved(runId);
        }
    }

    private void pruneStaleIndexLocked(List<DiagnosticRun> runs) {
        Set<String> existing = new HashSet<>();
        if (runs != null) {
            for (DiagnosticRun run : runs) {
                if (run.getId() != null) {
                    existing.add(run.getId());
                }
            }
        }
        for (String indexedId : store.getIndexedIds()) {
            if (!existing.contains(indexedId)) {
                store.removeIndexEntry(indexedId);
            }
        }
    }

    private static String normalizeDeviceId(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || "all".equalsIgnoreCase(trimmed)) {
            return null;
        }
        return trimmed;
    }

    private String newRunId() {
        byte[] bytes = new byte[12];
        secureRandom.nextBytes(bytes);
        return "run-" + HexFormat.of().formatHex(bytes);
    }

    private String newMarkerId() {
        byte[] bytes = new byte[8];
        secureRandom.nextBytes(bytes);
        return "marker-" + HexFormat.of().formatHex(bytes);
    }

    private static Instant parseMarkerInstant(String value) {
        String trimmed = value.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(trimmed).toInstant();
            } catch (DateTimeParseException e) {
                throw new BadRequestException(ERROR_INVALID_MARKER, e);
            }
        }
    }

    private static String validateMarkerLabel(String label) {
        if (label == null) {
            return null;
        }
        String trimmed = label.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_MARKER_LABEL_LENGTH) {
            throw new BadRequestException(ERROR_INVALID_MARKER);
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                throw new BadRequestException(ERROR_INVALID_MARKER);
            }
        }
        return trimmed;
    }

    private boolean isDeveloperModeActive() {
        return developerModeService != null && developerModeService.isActive();
    }

    private boolean isRunToolAllowed(DiagnosticRun run) {
        if (run == null || run.getTool() == null) {
            return true;
        }
        return registry.find(run.getTool())
                .map(descriptor -> descriptor.getGating() != DiagnosticToolGating.DEVELOPER_MODE
                        || isDeveloperModeActive())
                .orElse(isDeveloperModeActive());
    }

    private void assertToolAllowed(DiagnosticRun run) {
        if (!isRunToolAllowed(run)) {
            throw new ForbiddenException(ERROR_INACTIVE);
        }
    }

    public void recordAudit(String action, DiagnosticRun run, DiagnosticActor actor) {
        recordAuditEntry(action, run, actor);
    }

    private void recordAuditEntry(String action, DiagnosticRun run, DiagnosticActor actor) {
        if (auditStore == null || run == null) {
            return;
        }
        String adminUser = actor != null ? actor.getUser() : null;
        String adminSession = actor != null ? actor.getSession() : null;
        auditStore.record(new DiagnosticAuditEntry(clock.instant(), action, run.getId(), run.getTool(),
                run.getDeviceId(), adminUser, adminSession));
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static void transition(DiagnosticRun run, DiagnosticRunState next) {
        DiagnosticRunState current = run.getState();
        boolean valid = (current == DiagnosticRunState.PENDING && next == DiagnosticRunState.RUNNING)
                || (current == DiagnosticRunState.RUNNING && (next == DiagnosticRunState.COMPLETED
                || next == DiagnosticRunState.FAILED
                || next == DiagnosticRunState.CANCELLED
                || next == DiagnosticRunState.EXPIRED
                || next == DiagnosticRunState.INTERRUPTED))
                || (current == DiagnosticRunState.PENDING && (next == DiagnosticRunState.COMPLETED
                || next == DiagnosticRunState.CANCELLED
                || next == DiagnosticRunState.INTERRUPTED
                || next == DiagnosticRunState.EXPIRED
                || next == DiagnosticRunState.FAILED));
        if (!valid) {
            throw new ConflictException(ERROR_INVALID_STATE);
        }
        run.setState(next);
    }
}
