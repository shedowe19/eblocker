package org.eblocker.server.common.diagnostics;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.analysis.AnalysisContext;
import org.eblocker.server.common.analysis.AnalysisContextRequest;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Lifecycle service for diagnostic tool runs.
 *
 * Runs are persisted in Redis and survive navigation/reload. Active runs have
 * a bounded duration per tool; finished runs are kept for a configurable TTL
 * (default 1 h, max 24 h). Factory reset removes all Redis keys (the factory
 * reset script wipes the Redis data directory); Developer Mode deactivation
 * triggers {@link #onDeveloperModeDeactivated()}.
 */
@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, initPriority = 20, allowUninitializedCalls = true)
public class DiagnosticRunService {

    public static final String ERROR_INVALID_TOOL = "adminconsole.diagnostics.error.invalidTool";
    public static final String ERROR_INVALID_PARAMS = "adminconsole.diagnostics.error.invalidParams";
    public static final String ERROR_INVALID_ORIGIN = "adminconsole.diagnostics.error.invalidOrigin";
    public static final String ERROR_DEVICE_REQUIRED = "adminconsole.diagnostics.error.deviceRequired";
    public static final String ERROR_INVALID_DEVICE = "adminconsole.diagnostics.error.invalidDevice";
    public static final String ERROR_INVALID_STATE = "adminconsole.diagnostics.error.invalidState";
    public static final String ERROR_NOT_FOUND = "adminconsole.diagnostics.error.notFound";
    public static final String ERROR_CONFLICT_DEVICE = "adminconsole.diagnostics.error.conflictActiveDevice";
    public static final String ERROR_CONFLICT_LIMIT = "adminconsole.diagnostics.error.conflictMaxConcurrent";

    public static final long MAX_TTL_SECONDS = 24L * 3600L;
    public static final long DEFAULT_TTL_SECONDS = 3600L;

    private static final Logger log = LoggerFactory.getLogger(DiagnosticRunService.class);
    private static final Set<String> ALLOWED_CONTEXT_PARAMS = Set.of("preset", "from", "to", "compare", "unit");
    private static final int MAX_VIEW_LENGTH = 200;
    private static final int DEFAULT_RECENT_LIMIT = 20;
    private static final int MAX_RECENT_LIMIT = 100;
    private static final Pattern RUN_ID_PATTERN = Pattern.compile("^run-[0-9a-f]{24}$");

    private final DiagnosticToolRegistry registry;
    private final DiagnosticRunStore store;
    private final AnalysisWindow analysisWindow;
    private final DeviceService deviceService;
    private final DeveloperModeService developerModeService;
    private final DiagnosticRunAuditLog auditLog;
    private final Clock clock;
    private final ScheduledExecutorService scheduler;
    private final long runTtlSeconds;
    private final int maxConcurrentRuns;
    private final long maintenanceIntervalSeconds;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Object lock = new Object();
    private final Map<String, DiagnosticToolRunner> runners = new ConcurrentHashMap<>();
    private boolean initialized;
    private boolean scheduled;

    @Inject
    public DiagnosticRunService(DiagnosticToolRegistry registry,
                                DiagnosticRunStore store,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                DeveloperModeService developerModeService,
                                DiagnosticRunAuditLog auditLog,
                                Clock clock,
                                @Named("analysis.run.ttlSeconds") long runTtlSeconds,
                                @Named("analysis.run.maxConcurrent") int maxConcurrentRuns,
                                @Named("analysis.run.maintenanceIntervalSeconds") long maintenanceIntervalSeconds,
                                @Named("lowPrioScheduledExecutor") ScheduledExecutorService scheduler) {
        this.registry = registry;
        this.store = store;
        this.analysisWindow = analysisWindow;
        this.deviceService = deviceService;
        this.developerModeService = developerModeService;
        this.auditLog = auditLog;
        this.clock = clock;
        this.scheduler = scheduler;
        this.runTtlSeconds = clampTtl(runTtlSeconds);
        this.maxConcurrentRuns = Math.max(1, maxConcurrentRuns);
        this.maintenanceIntervalSeconds = maintenanceIntervalSeconds > 0 ? maintenanceIntervalSeconds : 30L;
        if (developerModeService != null) {
            developerModeService.addTeardownListener(this::onDeveloperModeDeactivated);
        }
    }

    public static long clampTtl(long ttlSeconds) {
        if (ttlSeconds <= 0) {
            return DEFAULT_TTL_SECONDS;
        }
        return Math.min(ttlSeconds, MAX_TTL_SECONDS);
    }

    public long getRunTtlSeconds() {
        return runTtlSeconds;
    }

    public int getMaxConcurrentRuns() {
        return maxConcurrentRuns;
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
                .orElseThrow(() -> new BadRequestException(ERROR_INVALID_TOOL));

        String deviceId = normalizeDeviceId(request.getDeviceId());
        if (descriptor.isDeviceRequired() && deviceId == null) {
            throw new BadRequestException(ERROR_DEVICE_REQUIRED);
        }
        if (deviceId != null && (deviceService == null || deviceService.getDeviceById(deviceId) == null)) {
            throw new BadRequestException(ERROR_INVALID_DEVICE);
        }

        Map<String, String> contextParams = validateParams(request.getParams());
        AnalysisContextRequest contextRequest = new AnalysisContextRequest();
        contextRequest.setPreset(contextParams.get("preset"));
        contextRequest.setFrom(contextParams.get("from"));
        contextRequest.setTo(contextParams.get("to"));
        contextRequest.setCompare(contextParams.get("compare"));
        contextRequest.setUnit(contextParams.get("unit"));
        contextRequest.setDeviceId(deviceId);
        AnalysisContext context = analysisWindow.resolve(contextRequest);

        DiagnosticRunOrigin origin = validateOrigin(request.getOrigin());

        synchronized (lock) {
            Instant now = clock.instant();
            expireDueLocked(now);
            List<DiagnosticRun> active = activeRunsLocked();

            if (DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(toolId)) {
                for (DiagnosticRun run : active) {
                    if (DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())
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
            run.setStartedAt(now);
            run.setEndsAt(now.plusSeconds(descriptor.getMaxDurationSeconds()));
            run.setProgress(new DiagnosticRunProgress(0, 0));
            run.setContext(context);
            run.setOrigin(origin);
            run.setExpiresAt(run.getEndsAt().plusSeconds(runTtlSeconds));
            transition(run, DiagnosticRunState.RUNNING);

            store.save(run);
            DiagnosticToolRunner runner = runners.get(toolId);
            if (runner != null) {
                try {
                    runner.onStart(run);
                } catch (RuntimeException e) {
                    log.warn("Diagnostic tool runner failed to start run {}", run.getId());
                    markFailedLocked(run);
                    auditLog.failed(run, auditActor);
                    throw e;
                }
            }
            auditLog.started(run, auditActor);
            return run;
        }
    }

    private void markFailedLocked(DiagnosticRun run) {
        Instant now = clock.instant();
        run.setState(DiagnosticRunState.FAILED);
        run.setFinishedAt(now);
        run.setExpiresAt(now.plusSeconds(runTtlSeconds));
        store.save(run);
    }

    public DiagnosticRun getRun(String id) {
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadOrThrow(id);
            if (run.getState().isActive() && !now.isBefore(run.getEndsAt())) {
                expireRunLocked(run, now);
            }
            return run;
        }
    }

    public DiagnosticRunsResponse listRuns(boolean activeOnly, int limit) {
        synchronized (lock) {
            Instant now = clock.instant();
            expireDueLocked(now);
            List<DiagnosticRun> all = store.findAll();
            pruneStaleIndexLocked(all);
            List<DiagnosticRun> active = new ArrayList<>();
            List<DiagnosticRun> recent = new ArrayList<>();
            for (DiagnosticRun run : all) {
                if (run.getState() == null) {
                    log.warn("Skipping diagnostic run {} with missing state", run.getId());
                    store.remove(run.getId());
                    continue;
                }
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
            int safeLimit = limit <= 0 ? DEFAULT_RECENT_LIMIT : Math.min(limit, MAX_RECENT_LIMIT);
            List<DiagnosticRun> limitedRecent = activeOnly
                    ? new ArrayList<>()
                    : new ArrayList<>(recent.subList(0, Math.min(recent.size(), safeLimit)));
            return new DiagnosticRunsResponse(active, limitedRecent);
        }
    }

    public DiagnosticRun endRun(String id, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadOrThrow(id);
            if (run.getState().isActive() && !now.isBefore(run.getEndsAt())) {
                expireRunLocked(run, now);
            }
            if (run.getState() == DiagnosticRunState.COMPLETED) {
                return run;
            }
            if (run.getState() != DiagnosticRunState.RUNNING) {
                throw new ConflictException(ERROR_INVALID_STATE);
            }
            transition(run, DiagnosticRunState.COMPLETED);
            run.setFinishedAt(now);
            run.setExpiresAt(now.plusSeconds(runTtlSeconds));
            store.save(run);
            invokeRunner("end", run, runner -> runner.onEnd(run));
            auditLog.completed(run, auditActor);
            return run;
        }
    }

    public DiagnosticRun cancelRun(String id, DiagnosticActor actor) {
        DiagnosticActor auditActor = actor != null ? actor : DiagnosticActor.adminconsole();
        synchronized (lock) {
            Instant now = clock.instant();
            DiagnosticRun run = loadOrThrow(id);
            if (run.getState().isActive() && !now.isBefore(run.getEndsAt())) {
                expireRunLocked(run, now);
            }
            if (run.getState() == DiagnosticRunState.CANCELLED) {
                return run;
            }
            if (!run.getState().isActive()) {
                throw new ConflictException(ERROR_INVALID_STATE);
            }
            transition(run, DiagnosticRunState.CANCELLED);
            run.setFinishedAt(now);
            run.setExpiresAt(now.plusSeconds(runTtlSeconds));
            store.save(run);
            invokeRunner("cancel", run, runner -> runner.onCancel(run));
            auditLog.cancelled(run, auditActor);
            return run;
        }
    }

    public void runMaintenance() {
        synchronized (lock) {
            Instant now = clock.instant();
            expireDueLocked(now);
            cleanupExpiredLocked(now);
        }
    }

    public void recoverInterruptedRuns() {
        synchronized (lock) {
            Instant now = clock.instant();
            List<DiagnosticRun> all = store.findAll();
            for (DiagnosticRun run : all) {
                if (run.getState() == null) {
                    log.warn("Removing corrupt diagnostic run {} with missing state", run.getId());
                    store.remove(run.getId());
                    continue;
                }
                if (run.getState().isActive()) {
                    transition(run, DiagnosticRunState.INTERRUPTED);
                    run.setFinishedAt(now);
                    run.setExpiresAt(now.plusSeconds(runTtlSeconds));
                    store.save(run);
                    invokeRunner("interrupt", run, runner -> runner.onInterrupt(run));
                    auditLog.interrupted(run, DiagnosticActor.system());
                }
            }
            cleanupExpiredLocked(now);
            pruneStaleIndexLocked(store.findAll());
        }
    }

    public void onDeveloperModeDeactivated() {
        synchronized (lock) {
            Instant now = clock.instant();
            List<DiagnosticRun> all = store.findAll();
            for (DiagnosticRun run : all) {
                if (run.getState() != null && run.getState().isActive()) {
                    transition(run, DiagnosticRunState.CANCELLED);
                    run.setFinishedAt(now);
                    run.setExpiresAt(now.plusSeconds(runTtlSeconds));
                    store.save(run);
                    invokeRunner("cancel", run, runner -> runner.onCancel(run));
                    auditLog.cancelled(run, DiagnosticActor.system());
                }
            }
            store.deleteAll();
        }
    }

    public void clearAllRuns() {
        synchronized (lock) {
            store.deleteAll();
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
            ReturnToValidator.validate(url.trim());
            url = url.trim();
        } else {
            url = null;
        }
        return new DiagnosticRunOrigin(origin.getView().trim(), url);
    }

    private Map<String, String> validateParams(Map<String, Object> params) {
        Map<String, String> result = new HashMap<>();
        if (params == null) {
            return result;
        }
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            String key = entry.getKey();
            if (key == null || !ALLOWED_CONTEXT_PARAMS.contains(key)) {
                throw new BadRequestException(ERROR_INVALID_PARAMS);
            }
            Object value = entry.getValue();
            if (!(value instanceof String)) {
                throw new BadRequestException(ERROR_INVALID_PARAMS);
            }
            String text = ((String) value).trim();
            if (text.isEmpty()) {
                continue;
            }
            result.put(key, text);
        }
        return result;
    }

    private DiagnosticRun loadOrThrow(String id) {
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
            store.remove(normalizedId);
            throw new NotFoundException(ERROR_NOT_FOUND);
        }
        return run;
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
            if (run.getState() != null && run.getState().isActive()
                    && run.getEndsAt() != null && !now.isBefore(run.getEndsAt())) {
                expireRunLocked(run, now);
            }
        }
    }

    private void expireRunLocked(DiagnosticRun run, Instant now) {
        Instant endsAt = run.getEndsAt() != null && run.getEndsAt().isBefore(now) ? run.getEndsAt() : now;
        transition(run, DiagnosticRunState.EXPIRED);
        run.setFinishedAt(endsAt);
        run.setExpiresAt(endsAt.plusSeconds(runTtlSeconds));
        store.save(run);
        invokeRunner("expire", run, runner -> runner.onExpire(run));
        auditLog.expired(run, DiagnosticActor.system());
    }

    private void cleanupExpiredLocked(Instant now) {
        List<DiagnosticRun> all = store.findAll();
        Set<String> existing = new HashSet<>();
        for (DiagnosticRun run : all) {
            existing.add(run.getId());
            if (run.getExpiresAt() != null && !now.isBefore(run.getExpiresAt())) {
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

    private static void transition(DiagnosticRun run, DiagnosticRunState next) {
        DiagnosticRunState current = run.getState();
        boolean valid = (current == DiagnosticRunState.PENDING && next == DiagnosticRunState.RUNNING)
                || (current == DiagnosticRunState.RUNNING && (next == DiagnosticRunState.COMPLETED
                || next == DiagnosticRunState.FAILED
                || next == DiagnosticRunState.CANCELLED
                || next == DiagnosticRunState.EXPIRED
                || next == DiagnosticRunState.INTERRUPTED))
                || (current == DiagnosticRunState.PENDING && (next == DiagnosticRunState.CANCELLED
                || next == DiagnosticRunState.INTERRUPTED));
        if (!valid) {
            throw new ConflictException(ERROR_INVALID_STATE);
        }
        run.setState(next);
    }
}
