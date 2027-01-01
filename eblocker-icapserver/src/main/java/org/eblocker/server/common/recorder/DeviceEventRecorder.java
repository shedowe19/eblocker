package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunMarker;
import org.eblocker.server.common.diagnostics.DiagnosticRunProgress;
import org.eblocker.server.common.diagnostics.DiagnosticRunState;
import org.eblocker.server.common.diagnostics.DiagnosticRunStore;
import org.eblocker.server.common.diagnostics.DiagnosticToolRegistry;
import org.eblocker.server.common.executor.NamedRunnable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded, metadata-only device event recorder (schema v1).
 *
 * <p>Hooks call the typed metadata methods below; they never pass raw
 * request/transaction objects. Recording is fail-open and inert (fast map
 * lookup, no allocations) when no active or preparing DEVICE_ANALYSIS run
 * exists for the device. Active runs keep a bounded in-memory ring and
 * persist asynchronously on a single worker to Redis
 * {@code analysis:run:{id}:events}.</p>
 */
@Singleton
public class DeviceEventRecorder {

    public static final int DEFAULT_MAX_EVENTS = 5000;
    public static final long DEFAULT_MAX_EVENT_BYTES = 2097152L;
    public static final int DEFAULT_PRE_ROLL_MAX_EVENTS = 500;
    public static final long DEFAULT_PRE_ROLL_SECONDS = 120L;

    public static final List<DeviceEventStage> EXPECTED_STAGES = Collections.unmodifiableList(List.of(
            DeviceEventStage.DNS_QUERY,
            DeviceEventStage.DNS_CNAME,
            DeviceEventStage.DNS_ANSWER,
            DeviceEventStage.FILTER_DECISION,
            DeviceEventStage.CONNECT_TCP,
            DeviceEventStage.TLS_HANDSHAKE,
            DeviceEventStage.QUIC,
            DeviceEventStage.ABORT,
            DeviceEventStage.TOR,
            DeviceEventStage.PLAYBACK_MARKER,
            DeviceEventStage.EXCEPTION,
            DeviceEventStage.SYSTEM));

    /**
     * Stages that are not instrumented in v1 (maintainer decision Q7:
     * CNAME/QUIC/TLS detail; TOR/EXCEPTION reserved for P3/P4).
     */
    public static final Set<DeviceEventStage> NOT_INSTRUMENTED_STAGES = Collections.unmodifiableSet(EnumSet.of(
            DeviceEventStage.DNS_CNAME,
            DeviceEventStage.TLS_HANDSHAKE,
            DeviceEventStage.QUIC,
            DeviceEventStage.TOR,
            DeviceEventStage.EXCEPTION));

    private static final Logger log = LoggerFactory.getLogger(DeviceEventRecorder.class);

    private final DiagnosticRunStore store;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final int maxEvents;
    private final long maxEventBytes;
    private final int preRollMaxEvents;
    private final long preRollSeconds;
    private final BlockingQueue<Runnable> queue = new LinkedBlockingDeque<>();
    private final Object lock = new Object();
    private final Object writeLock = new Object();
    private final Map<String, RunBuffer> activeRuns = new HashMap<>();
    private final Map<String, String> activeRunByDevice = new ConcurrentHashMap<>();
    private final Map<String, PreRollBuffer> preRollByDevice = new ConcurrentHashMap<>();
    private final Map<String, FinishedMeta> finishedRuns = new HashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private long epoch;
    private final AtomicLong lastWarnAt = new AtomicLong();
    private final AtomicInteger suppressedWarnings = new AtomicInteger();

    @Inject
    public DeviceEventRecorder(DiagnosticRunStore store,
                               ObjectMapper objectMapper,
                               Clock clock,
                               @Named("unlimitedCachePoolExecutor") Executor executor,
                               @Named("analysis.run.maxEvents") int maxEvents,
                               @Named("analysis.run.maxEventBytes") long maxEventBytes,
                               @Named("analysis.run.preRollMaxEvents") int preRollMaxEvents,
                               @Named("analysis.run.preRollSeconds") long preRollSeconds) {
        this(store, objectMapper, clock, executor, maxEvents, maxEventBytes, preRollMaxEvents, preRollSeconds, true);
    }

    private DeviceEventRecorder(DiagnosticRunStore store,
                                ObjectMapper objectMapper,
                                Clock clock,
                                Executor executor,
                                int maxEvents,
                                long maxEventBytes,
                                int preRollMaxEvents,
                                long preRollSeconds,
                                boolean startWorker) {
        this.store = store;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.maxEvents = maxEvents > 0 ? maxEvents : DEFAULT_MAX_EVENTS;
        this.maxEventBytes = maxEventBytes > 0 ? maxEventBytes : DEFAULT_MAX_EVENT_BYTES;
        this.preRollMaxEvents = preRollMaxEvents > 0 ? preRollMaxEvents : DEFAULT_PRE_ROLL_MAX_EVENTS;
        this.preRollSeconds = preRollSeconds < 0 ? DEFAULT_PRE_ROLL_SECONDS
                : Math.min(preRollSeconds, 600L);
        if (startWorker && executor != null) {
            try {
                executor.execute(new NamedRunnable("DeviceEventRecorder", this::runWorker));
            } catch (RuntimeException e) {
                warnFailure("worker-start", e);
            }
        }
    }

    public int getMaxEvents() {
        return maxEvents;
    }

    public long getMaxEventBytes() {
        return maxEventBytes;
    }

    public int getPreRollMaxEvents() {
        return preRollMaxEvents;
    }

    public long getPreRollSeconds() {
        return preRollSeconds;
    }

    /**
     * Fast, allocation-free check used by hooks before extracting metadata.
     */
    public boolean isCapturingDevice(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return false;
        }
        return activeRunByDevice.containsKey(deviceId) || preRollByDevice.containsKey(deviceId);
    }

    /**
     * Starts the bounded pre-roll buffer for a DEVICE_ANALYSIS run that is
     * still PENDING/preparing. The buffer is discarded when the run starts
     * (events are merged into the run) or finishes.
     */
    public void onRunPreparing(DiagnosticRun run) {
        try {
            if (run == null || run.getId() == null || run.getDeviceId() == null
                    || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                return;
            }
            if (run.getState() != null && run.getState() != DiagnosticRunState.PENDING) {
                return;
            }
            Instant now = now();
            synchronized (lock) {
                PreRollBuffer previous = preRollByDevice.get(run.getDeviceId());
                if (previous != null && !run.getId().equals(previous.runId)) {
                    // A newer preparing run replaces an abandoned pre-roll buffer.
                    preRollByDevice.remove(run.getDeviceId());
                }
                preRollByDevice.put(run.getDeviceId(), new PreRollBuffer(run.getId(), run.getDeviceId(), now));
            }
        } catch (RuntimeException e) {
            warnFailure("prepare", e);
        }
    }

    /**
     * Activates capture for a DEVICE_ANALYSIS run, merges and clears any
     * pre-roll buffer for the same device/run.
     */
    public void onRunStarted(DiagnosticRun run) {
        try {
            if (run == null || run.getId() == null || run.getDeviceId() == null
                    || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                return;
            }
            synchronized (lock) {
                PreRollBuffer preRoll = preRollByDevice.remove(run.getDeviceId());
                RunBuffer buffer = new RunBuffer(run.getId(), run.getDeviceId(), run.getExpiresAt());
                RunBuffer previous = activeRuns.put(run.getId(), buffer);
                if (previous != null) {
                    previous.active = false;
                }
                activeRunByDevice.put(run.getDeviceId(), run.getId());
                if (preRoll != null && run.getId().equals(preRoll.runId)) {
                    mergePreRoll(buffer, preRoll, run);
                }
            }
        } catch (RuntimeException e) {
            warnFailure("start", e);
        }
    }

    /**
     * Stops active capture for a run, flushes queued persistence and releases
     * its in-memory event ring. Persisted events remain readable until the run
     * is removed or its TTL expires.
     */
    public void onRunFinished(DiagnosticRun run) {
        try {
            if (run == null || run.getId() == null) {
                return;
            }
            FinishedMeta meta = null;
            boolean removePreRoll = false;
            synchronized (lock) {
                RunBuffer buffer = activeRuns.remove(run.getId());
                if (buffer != null) {
                    buffer.active = false;
                    activeRunByDevice.remove(buffer.deviceId, run.getId());
                    meta = new FinishedMeta(buffer.nextSeq, buffer.events.size(), buffer.dropped);
                    finishedRuns.put(run.getId(), meta);
                    buffer.events.clear();
                    buffer.bytes = 0;
                }
                PreRollBuffer preRoll = preRollByDevice.get(run.getDeviceId());
                if (preRoll != null && run.getId().equals(preRoll.runId)) {
                    preRollByDevice.remove(run.getDeviceId());
                    removePreRoll = true;
                    if (meta == null) {
                        meta = new FinishedMeta(1, 0, preRoll.dropped);
                        finishedRuns.put(run.getId(), meta);
                    } else {
                        meta.dropped += preRoll.dropped;
                    }
                }
            }
            if (meta != null || removePreRoll) {
                flushQueued();
            }
        } catch (RuntimeException e) {
            warnFailure("finish", e);
        }
    }

    /**
     * Stops capture and releases all in-memory state and queued persistence
     * for a removed/deleted run. Queued tasks for the removed run are skipped
     * by run id check.
     */
    public void onRunRemoved(String runId) {
        try {
            if (runId == null) {
                return;
            }
            synchronized (lock) {
                RunBuffer buffer = activeRuns.remove(runId);
                if (buffer != null) {
                    buffer.active = false;
                    activeRunByDevice.remove(buffer.deviceId, runId);
                    buffer.events.clear();
                    buffer.bytes = 0;
                }
                finishedRuns.remove(runId);
                preRollByDevice.entrySet().removeIf(entry -> runId.equals(entry.getValue().runId));
            }
        } catch (RuntimeException e) {
            warnFailure("remove", e);
        }
    }

    /**
     * Clears all in-memory buffers, finished counters and queued persistence
     * operations. Any pending write is skipped and no further write can start
     * for the previous epoch. Call before wiping analysis:* keys.
     */
    public void clearAll() {
        try {
            synchronized (writeLock) {
                synchronized (lock) {
                    epoch++;
                    queue.clear();
                    for (RunBuffer buffer : activeRuns.values()) {
                        buffer.active = false;
                        buffer.events.clear();
                        buffer.bytes = 0;
                    }
                    activeRuns.clear();
                    activeRunByDevice.clear();
                    preRollByDevice.clear();
                    finishedRuns.clear();
                }
            }
        } catch (RuntimeException e) {
            warnFailure("clear", e);
        }
    }

    /**
     * Waits for queued Redis persistence operations to complete (bounded).
     */
    public boolean flush() {
        return flushQueued();
    }

    public void shutdown() {
        running.set(false);
        queue.offer(() -> {
        });
    }

    /**
     * Returns current progress for a run, or null if the recorder does not
     * know this run (for example after a restart or for non-analysis tools).
     */
    public DiagnosticRunProgress getProgress(String runId) {
        if (runId == null) {
            return null;
        }
        synchronized (lock) {
            RunBuffer buffer = activeRuns.get(runId);
            if (buffer != null) {
                return new DiagnosticRunProgress(buffer.events.size(), buffer.dropped);
            }
            PreRollBuffer preRoll = preRollForRunLocked(runId);
            if (preRoll != null) {
                return new DiagnosticRunProgress(0, preRoll.dropped);
            }
            FinishedMeta meta = finishedRuns.get(runId);
            if (meta != null) {
                return new DiagnosticRunProgress(meta.events, meta.dropped);
            }
            return null;
        }
    }

    public void recordDnsQuery(String deviceId, String domain, String qtype, String source) {
        try {
            if (!isCapturingDevice(deviceId)) {
                return;
            }
            EventFields fields = new EventFields();
            fields.stage = DeviceEventStage.DNS_QUERY;
            fields.domain = domain;
            fields.qtype = qtype;
            fields.source = source;
            record(deviceId, fields);
        } catch (RuntimeException e) {
            warnFailure("dns-query", e);
        }
    }

    public void recordFilterDecision(String deviceId, String domain, String decision,
                                     String ruleType, String ruleId, Integer listId, String listName,
                                     Integer profileId, String target, String source) {
        try {
            if (!isCapturingDevice(deviceId)) {
                return;
            }
            EventFields fields = new EventFields();
            fields.stage = DeviceEventStage.FILTER_DECISION;
            fields.domain = domain;
            fields.decision = decision;
            fields.rule = new DeviceEventRule(ruleType, ruleId, listId, listName, profileId);
            fields.source = source;
            record(deviceId, fields);
        } catch (RuntimeException e) {
            warnFailure("filter-decision", e);
        }
    }

    public void recordAbort(String deviceId, String domain, String reason, String source) {
        try {
            if (!isCapturingDevice(deviceId)) {
                return;
            }
            EventFields fields = new EventFields();
            fields.stage = DeviceEventStage.ABORT;
            fields.domain = domain;
            fields.decision = reason;
            fields.source = source;
            record(deviceId, fields);
        } catch (RuntimeException e) {
            warnFailure("abort", e);
        }
    }

    public void recordConnectTcp(String deviceId, String domain, Integer port, String transport, String source) {
        try {
            if (!isCapturingDevice(deviceId)) {
                return;
            }
            EventFields fields = new EventFields();
            fields.stage = DeviceEventStage.CONNECT_TCP;
            fields.domain = domain;
            fields.port = port;
            fields.transport = transport;
            fields.source = source;
            record(deviceId, fields);
        } catch (RuntimeException e) {
            warnFailure("connect-tcp", e);
        }
    }

    public void recordTlsHandshake(String deviceId, String domain, Integer port, String outcome,
                                   Long latencyMs, String source) {
        try {
            if (!isCapturingDevice(deviceId)) {
                return;
            }
            EventFields fields = new EventFields();
            fields.stage = DeviceEventStage.TLS_HANDSHAKE;
            fields.domain = domain;
            fields.port = port;
            fields.transport = "tcp";
            fields.latencyMs = latencyMs;
            fields.decision = outcome;
            fields.source = source;
            record(deviceId, fields);
        } catch (RuntimeException e) {
            warnFailure("tls-handshake", e);
        }
    }

    /**
     * Records a PLAYBACK_MARKER event for a run. Active runs append through
     * the in-memory ring; finished runs append synchronously to the persisted
     * list while the run is retained.
     */
    public void recordPlaybackMarker(DiagnosticRun run, DiagnosticRunMarker marker) {
        try {
            if (run == null || run.getId() == null || marker == null) {
                return;
            }
            boolean active;
            synchronized (lock) {
                active = activeRuns.containsKey(run.getId()) || preRollForRunLocked(run.getId()) != null;
            }
            if (active) {
                EventFields fields = new EventFields();
                fields.stage = DeviceEventStage.PLAYBACK_MARKER;
                fields.tsOverride = marker.getAt();
                fields.source = "run-api";
                record(run.getDeviceId(), fields);
                return;
            }
            appendMarkerForInactiveRun(run, marker);
        } catch (RuntimeException e) {
            warnFailure("marker", e);
        }
    }

    private void appendMarkerForInactiveRun(DiagnosticRun run, DiagnosticRunMarker marker) {
        Instant ts = marker.getAt() != null ? marker.getAt().truncatedTo(ChronoUnit.MILLIS) : now();
        synchronized (writeLock) {
            try {
                FlushedState existing = loadPersistedState(run.getId());
                long seq = existing.maxSeq + 1;
                FinishedMeta meta = null;
                synchronized (lock) {
                    meta = finishedRuns.get(run.getId());
                }
                if (meta != null) {
                    seq = meta.nextSeq;
                }
                DeviceEvent event = buildEvent(run.getId(), run.getDeviceId(), seq, ts,
                        markerFields(marker));
                String json = serialize(event);
                int retained = existing.count + 1;
                int dropped = meta != null ? meta.dropped
                        : run.getProgress() != null ? run.getProgress().getDropped() : 0;
                if (retained > maxEvents) {
                    int overflow = retained - maxEvents;
                    retained = maxEvents;
                    dropped += overflow;
                }
                store.appendEvent(run.getId(), json, retained, run.getExpiresAt());
                synchronized (lock) {
                    FinishedMeta updated = meta != null ? meta : new FinishedMeta(seq + 1, retained, dropped);
                    updated.nextSeq = Math.max(updated.nextSeq, seq + 1);
                    updated.events = retained;
                    updated.dropped = dropped;
                    finishedRuns.put(run.getId(), updated);
                }
            } catch (RuntimeException e) {
                warnFailure("marker-persist", e);
            }
        }
    }

    private EventFields markerFields(DiagnosticRunMarker marker) {
        EventFields fields = new EventFields();
        fields.stage = DeviceEventStage.PLAYBACK_MARKER;
        fields.source = "run-api";
        return fields;
    }

    /**
     * Queries events ordered by seq with optional stage/domain filters.
     */
    public DeviceEventQueryResult queryEvents(DiagnosticRun run, long afterSeq,
                                              DeviceEventStage stage, String domain, int limit) {
        if (run == null || run.getId() == null) {
            return new DeviceEventQueryResult(Collections.emptyList(), availability(0, Collections.emptySet()),
                    null, false, 0);
        }
        String normalizedDomain = DeviceEventSanitizer.normalizeDomain(domain);
        List<DeviceEvent> allEvents;
        int dropped;
        synchronized (lock) {
            RunBuffer buffer = activeRuns.get(run.getId());
            if (buffer != null) {
                allEvents = new ArrayList<>(buffer.events.size());
                for (StoredEvent stored : buffer.events) {
                    allEvents.add(stored.event);
                }
                dropped = buffer.dropped;
            } else {
                FinishedMeta meta = finishedRuns.get(run.getId());
                dropped = meta != null ? meta.dropped
                        : run.getProgress() != null ? run.getProgress().getDropped() : 0;
                allEvents = null;
            }
        }
        if (allEvents == null) {
            allEvents = readPersistedEvents(run.getId());
        }
        List<DeviceEvent> filtered = new ArrayList<>();
        Set<DeviceEventStage> presentStages = EnumSet.noneOf(DeviceEventStage.class);
        for (DeviceEvent event : allEvents) {
            if (event == null) {
                continue;
            }
            if (event.getStage() != null) {
                presentStages.add(event.getStage());
            }
            if (event.getSeq() <= afterSeq) {
                continue;
            }
            if (stage != null && event.getStage() != stage) {
                continue;
            }
            if (domain != null && (normalizedDomain == null || !normalizedDomain.equals(event.getDomain()))) {
                continue;
            }
            filtered.add(event);
        }
        filtered.sort((a, b) -> Long.compare(a.getSeq(), b.getSeq()));
        int safeLimit = Math.max(1, limit);
        boolean hasMore = filtered.size() > safeLimit;
        List<DeviceEvent> page = hasMore
                ? new ArrayList<>(filtered.subList(0, safeLimit))
                : filtered;
        Long nextAfterSeq = hasMore && !page.isEmpty() ? page.get(page.size() - 1).getSeq() : null;
        boolean deviceAnalysis = DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool());
        return new DeviceEventQueryResult(Collections.unmodifiableList(page),
                deviceAnalysis ? availability(dropped, presentStages) : Collections.emptyList(),
                nextAfterSeq, hasMore, dropped);
    }

    private List<DeviceEvent> readPersistedEvents(String runId) {
        List<String> raw;
        try {
            raw = store.listEventJson(runId);
        } catch (RuntimeException e) {
            warnFailure("read", e);
            return Collections.emptyList();
        }
        List<DeviceEvent> events = new ArrayList<>(raw.size());
        for (String json : raw) {
            if (json == null) {
                continue;
            }
            try {
                DeviceEvent event = objectMapper.readValue(json, DeviceEvent.class);
                if (event != null) {
                    events.add(event);
                }
            } catch (Exception e) {
                warnFailure("deserialize", e);
            }
        }
        return events;
    }

    public static List<DeviceEventStageAvailability> availabilityFor(int dropped,
                                                                     Set<DeviceEventStage> presentStages) {
        Set<DeviceEventStage> present = presentStages != null ? presentStages : Collections.emptySet();
        List<DeviceEventStageAvailability> result = new ArrayList<>(EXPECTED_STAGES.size());
        for (DeviceEventStage stage : EXPECTED_STAGES) {
            if (stage == DeviceEventStage.SYSTEM && dropped > 0 && !present.contains(stage)) {
                result.add(new DeviceEventStageAvailability(stage, DeviceEventAvailability.DROPPED, dropped));
            } else if (present.contains(stage)) {
                result.add(new DeviceEventStageAvailability(stage, DeviceEventAvailability.MEASURED));
            } else if (NOT_INSTRUMENTED_STAGES.contains(stage)) {
                result.add(new DeviceEventStageAvailability(stage, DeviceEventAvailability.NOT_INSTRUMENTED));
            } else {
                result.add(new DeviceEventStageAvailability(stage, DeviceEventAvailability.NO_DATA));
            }
        }
        return Collections.unmodifiableList(result);
    }

    private List<DeviceEventStageAvailability> availability(int dropped, Set<DeviceEventStage> presentStages) {
        return availabilityFor(dropped, presentStages);
    }

    private void record(String deviceId, EventFields fields) {
        try {
            if (deviceId == null) {
                return;
            }
            if (!isCapturingDevice(deviceId)) {
                return;
            }
            Instant ts = fields.tsOverride != null ? fields.tsOverride.truncatedTo(ChronoUnit.MILLIS) : now();
            synchronized (lock) {
                RunBuffer buffer = activeRuns.get(activeRunByDevice.get(deviceId));
                if (buffer != null && buffer.active && deviceId.equals(buffer.deviceId)) {
                    long seq = buffer.nextSeq;
                    DeviceEvent event = buildEvent(buffer.runId, deviceId, seq, ts, fields);
                    String json = serialize(event);
                    appendToRun(buffer, event, json, ts);
                    enqueuePersist(buffer.runId, json, buffer.events.size(), buffer.expiresAt);
                    return;
                }
                PreRollBuffer preRoll = preRollByDevice.get(deviceId);
                if (preRoll != null) {
                    DeviceEvent event = buildEvent(preRoll.runId, deviceId, 0, ts, fields);
                    appendToPreRoll(preRoll, event, ts);
                }
            }
        } catch (RuntimeException e) {
            warnFailure("record", e);
        }
    }

    private DeviceEvent buildEvent(String runId, String deviceId, long seq, Instant ts, EventFields fields) {
        return new DeviceEvent(DeviceEvent.SCHEMA_VERSION, seq, ts, runId, deviceId, fields.stage,
                fields.domain, fields.qtype, fields.cname, fields.resolver, fields.ipVersion,
                fields.answers, fields.port, fields.transport, fields.latencyMs, fields.decision,
                fields.rule, fields.source,
                fields.availability != null ? fields.availability : DeviceEventAvailability.MEASURED);
    }

    private String serialize(DeviceEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            throw new IllegalStateException("Event serialization failed", e);
        }
    }

    private void appendToRun(RunBuffer buffer, DeviceEvent event, String json, Instant ts) {
        int bytes = utf8Length(json);
        if (bytes > maxEventBytes) {
            buffer.dropped++;
            return;
        }
        while (!buffer.events.isEmpty()
                && (buffer.events.size() + 1 > maxEvents || buffer.bytes + bytes > maxEventBytes)) {
            StoredEvent removed = buffer.events.removeFirst();
            buffer.bytes -= removed.bytes;
            buffer.dropped++;
        }
        buffer.events.addLast(new StoredEvent(event, bytes));
        buffer.bytes += bytes;
        buffer.nextSeq = Math.max(buffer.nextSeq, event.getSeq() + 1);
    }

    private void appendToPreRoll(PreRollBuffer preRoll, DeviceEvent event, Instant ts) {
        Instant cutoff = preRoll.startedAt.minusSeconds(preRollSeconds);
        while (!preRoll.events.isEmpty()) {
            DeviceEvent first = preRoll.events.peekFirst();
            if (first.getTs() != null && first.getTs().isBefore(cutoff)) {
                preRoll.events.removeFirst();
                preRoll.dropped++;
            } else {
                break;
            }
        }
        if (event.getTs() != null && event.getTs().isBefore(cutoff)) {
            return;
        }
        while (!preRoll.events.isEmpty() && preRoll.events.size() + 1 > preRollMaxEvents) {
            preRoll.events.removeFirst();
            preRoll.dropped++;
        }
        preRoll.events.addLast(event);
    }

    private void mergePreRoll(RunBuffer buffer, PreRollBuffer preRoll, DiagnosticRun run) {
        Instant startedAt = run.getStartedAt() != null ? run.getStartedAt() : now();
        Instant cutoff = startedAt.minusSeconds(preRollSeconds);
        if (preRoll.dropped > 0) {
            buffer.dropped += preRoll.dropped;
        }
        for (DeviceEvent draft : preRoll.events) {
            if (draft.getTs() != null && draft.getTs().isBefore(cutoff)) {
                continue;
            }
            long seq = buffer.nextSeq;
            DeviceEvent event = copyWithRunAndSeq(draft, buffer.runId, seq);
            String json = serialize(event);
            appendToRun(buffer, event, json, event.getTs());
            enqueuePersist(buffer.runId, json, buffer.events.size(), buffer.expiresAt);
        }
        preRoll.events.clear();
    }

    private DeviceEvent copyWithRunAndSeq(DeviceEvent e, String runId, long seq) {
        return new DeviceEvent(e.getV(), seq, e.getTs(), runId, e.getDeviceId(), e.getStage(), e.getDomain(),
                e.getQtype(), e.getCname(), e.getResolver(), e.getIpVersion(), e.getAnswers(), e.getPort(),
                e.getTransport(), e.getLatencyMs(), e.getDecision(), e.getRule(), e.getSource(), e.getAvailability());
    }

    private void enqueuePersist(String runId, String json, int retainCount, Instant expiresAt) {
        long taskEpoch;
        synchronized (lock) {
            taskEpoch = epoch;
        }
        queue.offer(() -> {
            synchronized (writeLock) {
                if (taskEpoch != epoch) {
                    return;
                }
                synchronized (lock) {
                    if (!activeRuns.containsKey(runId) && !finishedRuns.containsKey(runId)) {
                        return;
                    }
                }
                try {
                    store.appendEvent(runId, json, retainCount, expiresAt);
                } catch (RuntimeException e) {
                    warnFailure("persist", e);
                }
            }
        });
    }

    private boolean flushQueued() {
        if (!running.get()) {
            return true;
        }
        CountDownLatch latch = new CountDownLatch(1);
        queue.offer(latch::countDown);
        try {
            return latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void runWorker() {
        while (running.get()) {
            try {
                Runnable task = queue.poll(200, TimeUnit.MILLISECONDS);
                if (task != null) {
                    task.run();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                warnFailure("worker", t);
            }
        }
    }

    private PreRollBuffer preRollForRunLocked(String runId) {
        for (PreRollBuffer buffer : preRollByDevice.values()) {
            if (runId.equals(buffer.runId)) {
                return buffer;
            }
        }
        return null;
    }

    private FlushedState loadPersistedState(String runId) {
        List<String> raw = store.listEventJson(runId);
        long maxSeq = 0;
        int count = raw.size();
        for (String json : raw) {
            if (json == null) {
                continue;
            }
            try {
                DeviceEvent event = objectMapper.readValue(json, DeviceEvent.class);
                if (event != null && event.getSeq() > maxSeq) {
                    maxSeq = event.getSeq();
                }
            } catch (Exception e) {
                warnFailure("deserialize", e);
            }
        }
        return new FlushedState(maxSeq, count);
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    private static int utf8Length(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    private void warnFailure(String kind, Throwable e) {
        long now = System.currentTimeMillis();
        long last = lastWarnAt.get();
        if (now - last >= 60_000L && lastWarnAt.compareAndSet(last, now)) {
            int suppressed = suppressedWarnings.getAndSet(0);
            log.warn("Device event recorder {} failed ({}); further warnings suppressed for 60s",
                    kind, e != null ? e.getClass().getSimpleName() : "unknown");
            if (suppressed > 0) {
                log.debug("Device event recorder suppressed {} warnings", suppressed);
            }
        } else {
            suppressedWarnings.incrementAndGet();
        }
    }

    private static final class EventFields {
        DeviceEventStage stage;
        String domain;
        String qtype;
        String cname;
        DeviceEventResolver resolver;
        Integer ipVersion;
        List<String> answers;
        Integer port;
        String transport;
        Long latencyMs;
        String decision;
        DeviceEventRule rule;
        String source;
        DeviceEventAvailability availability;
        Instant tsOverride;
    }

    private static final class StoredEvent {
        final DeviceEvent event;
        final int bytes;

        StoredEvent(DeviceEvent event, int bytes) {
            this.event = event;
            this.bytes = bytes;
        }
    }

    private static final class RunBuffer {
        final String runId;
        final String deviceId;
        final Deque<StoredEvent> events = new ArrayDeque<>();
        final Instant expiresAt;
        long bytes;
        long nextSeq = 1;
        int dropped;
        boolean active = true;

        RunBuffer(String runId, String deviceId, Instant expiresAt) {
            this.runId = runId;
            this.deviceId = deviceId;
            this.expiresAt = expiresAt;
        }
    }

    private static final class PreRollBuffer {
        final String runId;
        final String deviceId;
        final Instant startedAt;

        PreRollBuffer(String runId, String deviceId, Instant startedAt) {
            this.runId = runId;
            this.deviceId = deviceId;
            this.startedAt = startedAt;
        }

        final Deque<DeviceEvent> events = new ArrayDeque<>();
        int dropped;
    }

    private static final class FinishedMeta {
        long nextSeq;
        int events;
        int dropped;

        FinishedMeta(long nextSeq, int events, int dropped) {
            this.nextSeq = nextSeq;
            this.events = events;
            this.dropped = dropped;
        }
    }

    private static final class FlushedState {
        final long maxSeq;
        final int count;

        FlushedState(long maxSeq, int count) {
            this.maxSeq = maxSeq;
            this.count = count;
        }
    }
}
