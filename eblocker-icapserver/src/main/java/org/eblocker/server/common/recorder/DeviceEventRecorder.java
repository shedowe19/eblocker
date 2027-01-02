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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded, metadata-only device event recorder (schema v1).
 *
 * <p>Hooks call the typed metadata methods below; they never pass raw
 * request/transaction objects. Recording is fail-open and inert (fast map
 * lookup, no allocations) when no active DEVICE_ANALYSIS run exists for the
 * device. Active runs keep a bounded in-memory ring and persist asynchronously
 * on a single worker (coalesced batches, pipelined Redis commands) to
 * {@code analysis:run:{id}:events}.</p>
 *
 * <p>While a DEVICE_ANALYSIS run is PENDING/preparing, hooks feed a bounded
 * per-device in-memory pre-roll ring (2 min / 500 events by default). The ring
 * is a bounded retention window over events actually captured while PENDING,
 * not a guaranteed capture period before start: production preparing is a
 * short async capture-arming handoff (typically milliseconds; deterministic
 * tests can hold it). When the run transitions to RUNNING the retained
 * candidates are merged into the run sequence with fresh monotonic
 * {@code seq} values; dropped pre-roll candidates are accounted separately and
 * carried into total drops.</p>
 */
@Singleton
public class DeviceEventRecorder {

    public static final int DEFAULT_MAX_EVENTS = 5000;
    public static final int MAX_EVENTS_LIMIT = 20000;
    public static final long DEFAULT_MAX_EVENT_BYTES = 2097152L;
    public static final long MAX_EVENT_BYTES_LIMIT = 64L * 1024 * 1024;
    public static final int DEFAULT_PERSISTENCE_QUEUE_CAPACITY = 256;
    public static final int MAX_PERSISTENCE_QUEUE_CAPACITY = 4096;
    public static final long FLUSH_TIMEOUT_MILLIS = 5000L;
    /**
     * Upper bounds for one active persistence append. Larger unpersisted
     * backlogs are drained in multiple bounded Redis commands so a burst in
     * the event ring cannot exceed the Jedis socket timeout on a single huge
     * command.
     */
    public static final int MAX_PERSIST_BATCH_EVENTS = 200;
    public static final long MAX_PERSIST_BATCH_BYTES = 128L * 1024;
    /**
     * Maximum bounded append commands one active run persistence request may
     * execute before yielding the worker/write lock. Remaining unpersisted
     * events are rescheduled through the normal active-persistence request so
     * queued final snapshots, markers and shutdown cannot be starved by a
     * sustained event stream.
     */
    public static final int MAX_PERSIST_BATCHES_PER_REQUEST = 4;
    public static final int DEFAULT_PRE_ROLL_MAX_EVENTS = 500;
    public static final long DEFAULT_PRE_ROLL_SECONDS = 120L;
    public static final long MAX_PRE_ROLL_SECONDS = 600L;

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
     * Stages that are never instrumented (P4.2): per-query CNAME/resolver
     * attribution is not observable without packet capture and is not
     * fabricated. {@code TLS_HANDSHAKE} and {@code QUIC} are conditionally
     * instrumented by local tls-forwarder/quic-proxy sinks: {@code measured}
     * when events exist, {@code no_data} while a sink heartbeat is registered
     * and {@code not_instrumented} when no sink is registered.
     */
    public static final Set<DeviceEventStage> NOT_INSTRUMENTED_STAGES = Collections.unmodifiableSet(EnumSet.of(
            DeviceEventStage.DNS_CNAME));

    /** Stages whose instrumentation depends on a registered local sink. */
    public static final Set<DeviceEventStage> CONDITIONAL_INSTRUMENTED_STAGES = Collections.unmodifiableSet(EnumSet.of(
            DeviceEventStage.TLS_HANDSHAKE,
            DeviceEventStage.QUIC));

    private static final Set<String> TLS_DECISIONS = Set.of("ok", "failed", "timeout", "blocked");
    private static final Set<String> QUIC_DECISIONS = Set.of("allowed", "blocked", "error", "unsupported");

    private static final Logger log = LoggerFactory.getLogger(DeviceEventRecorder.class);

    private final DiagnosticRunStore store;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final int maxEvents;
    private final long maxEventBytes;
    private final int persistenceQueueCapacity;
    private final int preRollMaxEvents;
    private final long preRollSeconds;
    private final BlockingQueue<PersistRequest> queue;
    private final Object lock = new Object();
    private final Object writeLock = new Object();
    private final Map<String, RunBuffer> activeRuns = new HashMap<>();
    private final Map<String, String> activeRunByDevice = new ConcurrentHashMap<>();
    private final Map<String, PreRollBuffer> preRollByDevice = new ConcurrentHashMap<>();
    private final Map<String, PreRollBuffer> preRollByRun = new HashMap<>();
    private final Map<String, FinishedMeta> finishedRuns = new HashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicLong persistenceQueueDropped = new AtomicLong();
    private final AtomicLong lastWarnAt = new AtomicLong();
    private final AtomicInteger suppressedWarnings = new AtomicInteger();
    private volatile DeviceEventInstrumentationRegistry instrumentationRegistry;
    private volatile Runnable captureStateListener;
    private long epoch;
    private int pendingPersistenceTasks;

    @Inject
    public DeviceEventRecorder(DiagnosticRunStore store,
                               ObjectMapper objectMapper,
                               Clock clock,
                               @Named("unlimitedCachePoolExecutor") Executor executor,
                               @Named("analysis.run.maxEvents") int maxEvents,
                               @Named("analysis.run.maxEventBytes") long maxEventBytes,
                               @Named("analysis.run.preRollMaxEvents") int preRollMaxEvents,
                               @Named("analysis.run.preRollSeconds") long preRollSeconds) {
        this(store, objectMapper, clock, executor, maxEvents, maxEventBytes,
                preRollMaxEvents, preRollSeconds, DEFAULT_PERSISTENCE_QUEUE_CAPACITY, true);
    }

    /**
     * Test/ops constructor with an explicit bounded persistence queue capacity.
     */
    public DeviceEventRecorder(DiagnosticRunStore store,
                               ObjectMapper objectMapper,
                               Clock clock,
                               Executor executor,
                               int maxEvents,
                               long maxEventBytes,
                               int preRollMaxEvents,
                               long preRollSeconds,
                               int queueCapacity) {
        this(store, objectMapper, clock, executor, maxEvents, maxEventBytes,
                preRollMaxEvents, preRollSeconds, queueCapacity, true);
    }

    private DeviceEventRecorder(DiagnosticRunStore store,
                                ObjectMapper objectMapper,
                                Clock clock,
                                Executor executor,
                                int maxEvents,
                                long maxEventBytes,
                                int preRollMaxEvents,
                                long preRollSeconds,
                                int queueCapacity,
                                boolean startWorker) {
        this.store = store;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.maxEvents = clampMaxEvents(maxEvents);
        this.maxEventBytes = clampMaxEventBytes(maxEventBytes);
        this.preRollMaxEvents = clampPreRollMaxEvents(preRollMaxEvents);
        this.preRollSeconds = clampPreRollSeconds(preRollSeconds);
        this.persistenceQueueCapacity = clampQueueCapacity(queueCapacity);
        this.queue = new ArrayBlockingQueue<>(this.persistenceQueueCapacity);
        if (startWorker && executor != null) {
            try {
                executor.execute(new NamedRunnable("DeviceEventRecorder", this::runWorker));
            } catch (RuntimeException e) {
                warnFailure("worker-start", e);
            }
        }
    }

    @Inject
    public void setInstrumentationRegistry(DeviceEventInstrumentationRegistry instrumentationRegistry) {
        this.instrumentationRegistry = instrumentationRegistry;
    }

    public void setCaptureStateListener(Runnable listener) {
        this.captureStateListener = listener;
    }

    public void removeCaptureStateListener(Runnable listener) {
        if (listener != null && captureStateListener == listener) {
            captureStateListener = null;
        }
    }

    public Set<String> getActiveDeviceIds() {
        Set<String> devices = new java.util.HashSet<>(activeRunByDevice.keySet());
        synchronized (lock) {
            devices.addAll(preRollByDevice.keySet());
        }
        return Collections.unmodifiableSet(devices);
    }

    public Set<DeviceEventStage> getInstrumentedStages() {
        DeviceEventInstrumentationRegistry registry = instrumentationRegistry;
        if (registry == null) {
            return Collections.emptySet();
        }
        try {
            return registry.instrumentedStages(Instant.now(clock));
        } catch (RuntimeException e) {
            return Collections.emptySet();
        }
    }

    private void notifyCaptureStateChanged() {
        Runnable listener = captureStateListener;
        if (listener != null) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                warnFailure("capture-state", e);
            }
        }
    }

    public static int clampMaxEvents(int value) {
        if (value <= 0) {
            return DEFAULT_MAX_EVENTS;
        }
        return Math.min(value, MAX_EVENTS_LIMIT);
    }

    public static long clampMaxEventBytes(long value) {
        if (value <= 0) {
            return DEFAULT_MAX_EVENT_BYTES;
        }
        return Math.min(value, MAX_EVENT_BYTES_LIMIT);
    }

    public static int clampQueueCapacity(int value) {
        if (value <= 0) {
            return DEFAULT_PERSISTENCE_QUEUE_CAPACITY;
        }
        return Math.min(value, MAX_PERSISTENCE_QUEUE_CAPACITY);
    }

    public static int clampPreRollMaxEvents(int value) {
        if (value <= 0) {
            return DEFAULT_PRE_ROLL_MAX_EVENTS;
        }
        return Math.min(value, MAX_EVENTS_LIMIT);
    }

    public static long clampPreRollSeconds(long value) {
        if (value <= 0) {
            return DEFAULT_PRE_ROLL_SECONDS;
        }
        return Math.min(value, MAX_PRE_ROLL_SECONDS);
    }

    public int getMaxEvents() {
        return maxEvents;
    }

    public long getMaxEventBytes() {
        return maxEventBytes;
    }

    public int getPersistenceQueueCapacity() {
        return persistenceQueueCapacity;
    }

    public int getPreRollMaxEvents() {
        return preRollMaxEvents;
    }

    public long getPreRollSeconds() {
        return preRollSeconds;
    }

    public long getPersistenceQueueDroppedCount() {
        return persistenceQueueDropped.get();
    }

    public int getPendingPersistenceCount() {
        synchronized (lock) {
            return pendingPersistenceTasks;
        }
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

    public boolean isRunActive(String runId) {
        if (runId == null) {
            return false;
        }
        synchronized (lock) {
            RunBuffer buffer = activeRuns.get(runId);
            if (buffer != null && buffer.active) {
                return true;
            }
            PreRollBuffer preRoll = preRollByRun.get(runId);
            return preRoll != null && preRoll.active;
        }
    }

    public boolean isPreparingRun(String runId, String deviceId) {
        if (runId == null || deviceId == null) {
            return false;
        }
        synchronized (lock) {
            PreRollBuffer preRoll = preRollByRun.get(runId);
            return preRoll != null && preRoll.active && deviceId.equals(preRoll.deviceId);
        }
    }

    /**
     * Starts the bounded in-memory pre-roll buffer for a DEVICE_ANALYSIS run
     * that is still PENDING/preparing. The buffer is released when the run
     * transitions to RUNNING (retained candidates are merged into the run
     * sequence) or finishes/expires/restarts/deactivates.
     */
    public void onRunPreparing(DiagnosticRun run) {
        try {
            if (run == null || run.getId() == null || run.getDeviceId() == null
                    || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                return;
            }
            if (run.getState() != DiagnosticRunState.PENDING) {
                return;
            }
            boolean changed = false;
            synchronized (lock) {
                if (activeRunByDevice.containsKey(run.getDeviceId())) {
                    return;
                }
                PreRollBuffer previousByDevice = preRollByDevice.remove(run.getDeviceId());
                if (previousByDevice != null) {
                    previousByDevice.active = false;
                    preRollByRun.remove(previousByDevice.runId, previousByDevice);
                }
                PreRollBuffer previousByRun = preRollByRun.remove(run.getId());
                if (previousByRun != null) {
                    previousByRun.active = false;
                    preRollByDevice.remove(previousByRun.deviceId, previousByRun);
                }
                PreRollBuffer buffer = new PreRollBuffer(run.getId(), run.getDeviceId());
                preRollByDevice.put(run.getDeviceId(), buffer);
                preRollByRun.put(run.getId(), buffer);
                changed = true;
            }
            if (changed) {
                notifyCaptureStateChanged();
            }
        } catch (RuntimeException e) {
            warnFailure("prepare", e);
        }
    }

    /**
     * Activates capture for a DEVICE_ANALYSIS run and merges any pre-roll
     * candidates for the same run/device into the run event sequence.
     */
    public void onRunStarted(DiagnosticRun run) {
        try {
            if (run == null || run.getId() == null || run.getDeviceId() == null
                    || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                return;
            }
            boolean changed = false;
            synchronized (lock) {
                PreRollBuffer preRoll = preRollByRun.remove(run.getId());
                if (preRoll != null) {
                    preRoll.active = false;
                    preRollByDevice.remove(preRoll.deviceId, preRoll);
                }
                PreRollBuffer devicePreRoll = preRollByDevice.remove(run.getDeviceId());
                if (devicePreRoll != null) {
                    devicePreRoll.active = false;
                    preRollByRun.remove(devicePreRoll.runId, devicePreRoll);
                    if (preRoll == null && run.getId().equals(devicePreRoll.runId)) {
                        preRoll = devicePreRoll;
                    }
                }
                RunBuffer buffer = new RunBuffer(run.getId(), run.getDeviceId(), run.getExpiresAt());
                RunBuffer previous = activeRuns.put(run.getId(), buffer);
                if (previous != null) {
                    previous.active = false;
                }
                activeRunByDevice.put(run.getDeviceId(), run.getId());
                if (preRoll != null && run.getId().equals(preRoll.runId)
                        && run.getDeviceId().equals(preRoll.deviceId)) {
                    mergePreRollLocked(buffer, preRoll, run);
                    if (!buffer.events.isEmpty()) {
                        scheduleActivePersistLocked(buffer);
                    }
                }
                changed = true;
            }
            if (changed) {
                notifyCaptureStateChanged();
            }
        } catch (RuntimeException e) {
            warnFailure("start", e);
        }
    }

    /**
     * Stops active capture for a run, releases its in-memory event ring and
     * schedules a final snapshot write. Persisted events remain readable until
     * the run is removed or its TTL expires. Callers flush outside service
     * locks when synchronous visibility is required.
     */
    public void onRunFinished(DiagnosticRun run) {
        try {
            if (run == null || run.getId() == null) {
                return;
            }
            boolean changed = false;
            synchronized (lock) {
                PreRollBuffer preRoll = preRollByRun.remove(run.getId());
                if (preRoll != null) {
                    preRoll.active = false;
                    preRollByDevice.remove(preRoll.deviceId, preRoll);
                    changed = true;
                }
                RunBuffer buffer = activeRuns.remove(run.getId());
                if (buffer != null) {
                    buffer.active = false;
                    activeRunByDevice.remove(buffer.deviceId, run.getId());
                    if (preRoll != null && run.getId().equals(preRoll.runId)) {
                        buffer.dropped += preRoll.dropped;
                        buffer.preRollDropped += preRoll.dropped;
                    }
                    FinishedMeta meta = new FinishedMeta(buffer.nextSeq, buffer.events.size(), buffer.dropped);
                    meta.preRollEvents = buffer.preRollEvents;
                    meta.preRollDropped = buffer.preRollDropped;
                    finishedRuns.put(run.getId(), meta);
                    Instant expiresAt = run.getExpiresAt() != null ? run.getExpiresAt() : buffer.expiresAt;
                    buffer.expiresAt = expiresAt;
                    List<String> snapshot = new ArrayList<>(buffer.events.size());
                    for (StoredEvent stored : buffer.events) {
                        snapshot.add(stored.json);
                    }
                    boolean hadData = !snapshot.isEmpty() || buffer.persistedSeq > 0;
                    buffer.events.clear();
                    buffer.bytes = 0;
                    if (hadData) {
                        enqueuePersistenceLocked(PersistRequest.finalSnapshot(buffer.runId, epoch,
                                Collections.unmodifiableList(snapshot), snapshot.size(), expiresAt));
                    }
                    changed = true;
                } else if (preRoll != null && run.getId().equals(preRoll.runId)) {
                    FinishedMeta meta = new FinishedMeta(1, 0, preRoll.dropped);
                    meta.preRollDropped = preRoll.dropped;
                    finishedRuns.put(run.getId(), meta);
                    preRoll.events.clear();
                    preRoll.bytes = 0;
                }
            }
            if (changed) {
                notifyCaptureStateChanged();
            }
        } catch (RuntimeException e) {
            warnFailure("finish", e);
        }
    }

    /**
     * Stops capture and releases all in-memory state for a removed/deleted
     * run. Waits for an in-flight write so no stale write can recreate keys
     * after the caller deletes them.
     */
    public void onRunRemoved(String runId) {
        try {
            if (runId == null) {
                return;
            }
            boolean changed = false;
            synchronized (writeLock) {
                synchronized (lock) {
                    PreRollBuffer preRoll = preRollByRun.remove(runId);
                    if (preRoll != null) {
                        preRoll.active = false;
                        preRollByDevice.remove(preRoll.deviceId, preRoll);
                        preRoll.events.clear();
                        preRoll.bytes = 0;
                        changed = true;
                    }
                    RunBuffer buffer = activeRuns.remove(runId);
                    if (buffer != null) {
                        buffer.active = false;
                        activeRunByDevice.remove(buffer.deviceId, runId);
                        buffer.events.clear();
                        buffer.bytes = 0;
                        changed = true;
                    }
                    finishedRuns.remove(runId);
                }
            }
            if (changed) {
                notifyCaptureStateChanged();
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
            boolean hadActive;
            synchronized (writeLock) {
                synchronized (lock) {
                    epoch++;
                    queue.clear();
                    pendingPersistenceTasks = 0;
                    hadActive = !activeRuns.isEmpty() || !preRollByDevice.isEmpty();
                    for (RunBuffer buffer : activeRuns.values()) {
                        buffer.active = false;
                        buffer.events.clear();
                        buffer.bytes = 0;
                    }
                    for (PreRollBuffer preRoll : preRollByDevice.values()) {
                        preRoll.active = false;
                        preRoll.events.clear();
                        preRoll.bytes = 0;
                    }
                    activeRuns.clear();
                    activeRunByDevice.clear();
                    preRollByDevice.clear();
                    preRollByRun.clear();
                    finishedRuns.clear();
                    lock.notifyAll();
                }
            }
            if (hadActive) {
                notifyCaptureStateChanged();
            }
        } catch (RuntimeException e) {
            warnFailure("clear", e);
        }
    }

    /**
     * Waits (bounded, outside service locks) for queued Redis persistence.
     */
    public boolean flush() {
        return flush(FLUSH_TIMEOUT_MILLIS);
    }

    public boolean flush(long timeoutMillis) {
        long timeout = Math.max(1L, timeoutMillis);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        synchronized (lock) {
            while (pendingPersistenceTasks > 0) {
                long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0) {
                    return false;
                }
                try {
                    TimeUnit.NANOSECONDS.timedWait(lock, remainingNanos);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }

    public void shutdown() {
        running.set(false);
        synchronized (lock) {
            lock.notifyAll();
        }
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
            FinishedMeta meta = finishedRuns.get(runId);
            if (meta != null) {
                return new DiagnosticRunProgress(meta.events, meta.dropped);
            }
            PreRollBuffer preRoll = preRollByRun.get(runId);
            if (preRoll != null && preRoll.active) {
                return new DiagnosticRunProgress(preRoll.events.size(), preRoll.dropped);
            }
            return null;
        }
    }

    /**
     * Returns pre-roll event and dropped counts for a run: while preparing the
     * buffered candidate count/drops, after merge the merged pre-roll event
     * count and candidate drops (total run drops still include these).
     */
    public PreRollStats getPreRollStats(String runId) {
        if (runId == null) {
            return new PreRollStats(0, 0);
        }
        synchronized (lock) {
            RunBuffer buffer = activeRuns.get(runId);
            if (buffer != null) {
                return new PreRollStats(buffer.preRollEvents, buffer.preRollDropped);
            }
            FinishedMeta meta = finishedRuns.get(runId);
            if (meta != null) {
                return new PreRollStats(meta.preRollEvents, meta.preRollDropped);
            }
            PreRollBuffer preRoll = preRollByRun.get(runId);
            if (preRoll != null && preRoll.active) {
                return new PreRollStats(preRoll.events.size(), preRoll.dropped);
            }
            return new PreRollStats(0, 0);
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

    /**
     * Records a bounded, content-free TOR summary event (decision token, optional
     * latency, source) for an active DEVICE_ANALYSIS run. No targets, cookies or
     * control data are stored.
     */
    public void recordTorSummary(String deviceId, String decision, Long latencyMs, String source) {
        try {
            if (!isCapturingDevice(deviceId)) {
                return;
            }
            EventFields fields = new EventFields();
            fields.stage = DeviceEventStage.TOR;
            fields.decision = decision;
            fields.latencyMs = latencyMs;
            fields.source = source;
            record(deviceId, fields);
        } catch (RuntimeException e) {
            warnFailure("tor", e);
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

    /**
     * Appends a PLAYBACK_MARKER event while the caller holds the diagnostic
     * run service lock. Returns false when the run is not actively captured
     * (terminal, expired or recorder restarted) so the caller can use the
     * ordered inactive marker path after releasing the lock.
     */
    public boolean recordPlaybackMarkerForActiveRun(DiagnosticRun run, DiagnosticRunMarker marker) {
        try {
            if (run == null || run.getId() == null || marker == null
                    || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                return false;
            }
            Instant ts = marker.getAt() != null ? marker.getAt().truncatedTo(ChronoUnit.MILLIS) : now();
            return recordRunApiEventForActiveRun(run, ts, markerFields());
        } catch (RuntimeException e) {
            warnFailure("marker", e);
            return true;
        }
    }

    /**
     * Records a PLAYBACK_MARKER event for a DEVICE_ANALYSIS run. Active runs
     * append through the in-memory ring; finished runs enqueue an ordered
     * marker persistence request behind any pending final snapshot. Other
     * tools are ignored.
     */
    public void recordPlaybackMarker(DiagnosticRun run, DiagnosticRunMarker marker) {
        try {
            if (run == null || run.getId() == null || marker == null
                    || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                return;
            }
            if (recordPlaybackMarkerForActiveRun(run, marker)) {
                return;
            }
            Instant ts = marker.getAt() != null ? marker.getAt().truncatedTo(ChronoUnit.MILLIS) : now();
            recordRunApiEventAfterFinish(run, ts, markerFields(), "marker-persist");
        } catch (RuntimeException e) {
            warnFailure("marker", e);
        }
    }

    /**
     * Appends an EXCEPTION event while the caller holds the diagnostic run
     * service lock. Returns false when the run is not actively captured so
     * the caller can use the ordered inactive path after releasing the lock.
     */
    public boolean recordExceptionForActiveRun(DiagnosticRun run, String domain, String decision) {
        try {
            if (run == null || run.getId() == null || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                return false;
            }
            return recordRunApiEventForActiveRun(run, now(), exceptionFields(domain, decision));
        } catch (RuntimeException e) {
            warnFailure("exception", e);
            return true;
        }
    }

    /**
     * Records an EXCEPTION event (created/expired/ended) for a
     * DEVICE_ANALYSIS run. Active runs append through the in-memory ring;
     * finished runs use the ordered persistence path behind pending snapshots.
     */
    public void recordExceptionEvent(DiagnosticRun run, String domain, String decision) {
        try {
            if (run == null || run.getId() == null || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
                return;
            }
            Instant ts = now();
            if (recordRunApiEventForActiveRun(run, ts, exceptionFields(domain, decision))) {
                return;
            }
            recordRunApiEventAfterFinish(run, ts, exceptionFields(domain, decision), "exception-persist");
        } catch (RuntimeException e) {
            warnFailure("exception", e);
        }
    }

    private boolean recordRunApiEventForActiveRun(DiagnosticRun run, Instant ts, EventFields fields) {
        synchronized (lock) {
            RunBuffer buffer = activeRuns.get(run.getId());
            if (buffer != null && buffer.active) {
                long seq = buffer.nextSeq;
                DeviceEvent event = buildEvent(buffer.runId, run.getDeviceId(), seq, ts, fields);
                String json = serialize(event);
                if (!appendToRun(buffer, event, json)) {
                    return true;
                }
                scheduleActivePersistLocked(buffer);
                return true;
            }
            PreRollBuffer preRoll = preRollByRun.get(run.getId());
            if (preRoll != null && preRoll.active
                    && run.getDeviceId() != null && run.getDeviceId().equals(preRoll.deviceId)) {
                DeviceEvent event = buildEvent(preRoll.runId, run.getDeviceId(), 0, ts, fields);
                String json = serialize(event);
                appendToPreRollLocked(preRoll, event, json, ts);
                return true;
            }
            return false;
        }
    }

    private void recordRunApiEventAfterFinish(DiagnosticRun run, Instant ts, EventFields fields, String failureKind) {
        FinishedMeta meta;
        synchronized (lock) {
            meta = finishedRuns.get(run.getId());
            if (meta != null) {
                long seq = meta.nextSeq;
                DeviceEvent event = buildEvent(run.getId(), run.getDeviceId(), seq, ts, fields);
                String json = serialize(event);
                int newCount = meta.events + 1;
                int retained = Math.min(newCount, maxEvents);
                int dropped = meta.dropped + Math.max(0, newCount - maxEvents);
                meta.nextSeq = Math.max(meta.nextSeq, seq + 1);
                meta.events = retained;
                meta.dropped = dropped;
                if (!enqueuePersistenceLocked(PersistRequest.marker(run.getId(), epoch, json,
                        retained, run.getExpiresAt()))) {
                    meta.dropped++;
                }
                return;
            }
        }
        appendRunApiEventForRestartRun(run, ts, fields, failureKind);
    }

    private void appendRunApiEventForRestartRun(DiagnosticRun run, Instant ts, EventFields fields, String failureKind) {
        synchronized (writeLock) {
            try {
                if (store.find(run.getId()).isEmpty()) {
                    return;
                }
                FlushedState existing = loadPersistedState(run.getId());
                long seq = existing.maxSeq + 1;
                DeviceEvent event = buildEvent(run.getId(), run.getDeviceId(), seq, ts, fields);
                String json = serialize(event);
                int retained = existing.count + 1;
                int dropped = run.getProgress() != null ? run.getProgress().getDropped() : 0;
                if (retained > maxEvents) {
                    int overflow = retained - maxEvents;
                    retained = maxEvents;
                    dropped += overflow;
                }
                store.appendEvents(run.getId(), List.of(json), retained, run.getExpiresAt());
                synchronized (lock) {
                    FinishedMeta updated = new FinishedMeta(seq + 1, retained, dropped);
                    finishedRuns.put(run.getId(), updated);
                }
            } catch (RuntimeException e) {
                warnFailure(failureKind, e);
            }
        }
    }

    private EventFields markerFields() {
        EventFields fields = new EventFields();
        fields.stage = DeviceEventStage.PLAYBACK_MARKER;
        fields.source = "run-api";
        return fields;
    }

    private EventFields exceptionFields(String domain, String decision) {
        EventFields fields = new EventFields();
        fields.stage = DeviceEventStage.EXCEPTION;
        fields.domain = domain;
        fields.decision = decision;
        fields.source = "run-api";
        return fields;
    }

    /**
     * Queries events ordered by seq with optional stage/domain filters.
     */
    public DeviceEventQueryResult queryEvents(DiagnosticRun run, long afterSeq,
                                              DeviceEventStage stage, String domain, int limit) {
        if (run == null || run.getId() == null
                || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            return new DeviceEventQueryResult(Collections.emptyList(), Collections.emptyList(),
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
                PreRollBuffer preRoll = preRollByRun.get(run.getId());
                if (preRoll != null && preRoll.active) {
                    allEvents = materializePreRollLocked(preRoll);
                    dropped = preRoll.dropped;
                } else {
                    FinishedMeta meta = finishedRuns.get(run.getId());
                    dropped = meta != null ? meta.dropped
                            : run.getProgress() != null ? run.getProgress().getDropped() : 0;
                    allEvents = null;
                }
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
        return new DeviceEventQueryResult(Collections.unmodifiableList(page),
                availability(dropped, presentStages), nextAfterSeq, hasMore, dropped);
    }

    /**
     * Returns all retained events for a DEVICE_ANALYSIS run ordered by seq
     * (active in-memory ring or persisted list). Read-only timeline/summary/
     * comparison/export callers use this instead of paging.
     */
    public List<DeviceEvent> listAllEvents(DiagnosticRun run) {
        if (run == null || run.getId() == null
                || !DiagnosticToolRegistry.DEVICE_ANALYSIS.equals(run.getTool())) {
            return Collections.emptyList();
        }
        List<DeviceEvent> allEvents;
        synchronized (lock) {
            RunBuffer buffer = activeRuns.get(run.getId());
            if (buffer != null) {
                allEvents = new ArrayList<>(buffer.events.size());
                for (StoredEvent stored : buffer.events) {
                    allEvents.add(stored.event);
                }
            } else {
                PreRollBuffer preRoll = preRollByRun.get(run.getId());
                if (preRoll != null && preRoll.active) {
                    allEvents = materializePreRollLocked(preRoll);
                } else {
                    allEvents = null;
                }
            }
        }
        if (allEvents == null) {
            allEvents = readPersistedEvents(run.getId());
        }
        List<DeviceEvent> result = new ArrayList<>();
        for (DeviceEvent event : allEvents) {
            if (event != null) {
                result.add(event);
            }
        }
        result.sort((a, b) -> Long.compare(a.getSeq(), b.getSeq()));
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns the cumulative dropped event count for a run.
     */
    public int getDropped(DiagnosticRun run) {
        if (run == null || run.getId() == null) {
            return 0;
        }
        synchronized (lock) {
            RunBuffer buffer = activeRuns.get(run.getId());
            if (buffer != null) {
                return buffer.dropped;
            }
            FinishedMeta meta = finishedRuns.get(run.getId());
            if (meta != null) {
                return meta.dropped;
            }
            PreRollBuffer preRoll = preRollByRun.get(run.getId());
            if (preRoll != null && preRoll.active) {
                return preRoll.dropped;
            }
        }
        return run.getProgress() != null ? run.getProgress().getDropped() : 0;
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
        return availabilityFor(dropped, presentStages, Collections.emptySet());
    }

    public static List<DeviceEventStageAvailability> availabilityFor(int dropped,
                                                                     Set<DeviceEventStage> presentStages,
                                                                     Set<DeviceEventStage> instrumentedStages) {
        Set<DeviceEventStage> present = presentStages != null ? presentStages : Collections.emptySet();
        Set<DeviceEventStage> instrumented = instrumentedStages != null ? instrumentedStages : Collections.emptySet();
        List<DeviceEventStageAvailability> result = new ArrayList<>(EXPECTED_STAGES.size());
        for (DeviceEventStage stage : EXPECTED_STAGES) {
            if (NOT_INSTRUMENTED_STAGES.contains(stage)) {
                result.add(new DeviceEventStageAvailability(stage, DeviceEventAvailability.NOT_INSTRUMENTED));
            } else if (stage == DeviceEventStage.SYSTEM && dropped > 0 && !present.contains(stage)) {
                result.add(new DeviceEventStageAvailability(stage, DeviceEventAvailability.DROPPED, dropped));
            } else if (present.contains(stage)) {
                result.add(new DeviceEventStageAvailability(stage, DeviceEventAvailability.MEASURED));
            } else if (CONDITIONAL_INSTRUMENTED_STAGES.contains(stage)
                    && !instrumented.contains(stage)) {
                result.add(new DeviceEventStageAvailability(stage, DeviceEventAvailability.NOT_INSTRUMENTED));
            } else {
                result.add(new DeviceEventStageAvailability(stage, DeviceEventAvailability.NO_DATA));
            }
        }
        return Collections.unmodifiableList(result);
    }

    private List<DeviceEventStageAvailability> availability(int dropped, Set<DeviceEventStage> presentStages) {
        return availabilityFor(dropped, presentStages, getInstrumentedStages());
    }

    /**
     * Records a strictly validated metadata-only event from a local event sink
     * (tls-forwarder or quic-proxy). Only TLS_HANDSHAKE and QUIC stages with
     * allowlisted decisions are accepted; recording is inert without an active
     * DEVICE_ANALYSIS run for the device.
     */
    public void recordExternalEvent(String deviceId, DeviceEventStage stage, String domain, Integer port,
                                    String transport, Long latencyMs, String decision, String source,
                                    Instant ts) {
        try {
            if (deviceId == null || stage == null) {
                return;
            }
            if (!isCapturingDevice(deviceId)) {
                return;
            }
            String normalizedDecision = decision != null ? decision.trim().toLowerCase(java.util.Locale.ROOT) : null;
            if (stage == DeviceEventStage.TLS_HANDSHAKE) {
                if (!TLS_DECISIONS.contains(normalizedDecision)) {
                    return;
                }
            } else if (stage == DeviceEventStage.QUIC) {
                if (!QUIC_DECISIONS.contains(normalizedDecision)) {
                    return;
                }
            } else {
                return;
            }
            EventFields fields = new EventFields();
            fields.stage = stage;
            fields.domain = domain;
            fields.port = port;
            fields.transport = transport;
            fields.latencyMs = latencyMs;
            fields.decision = normalizedDecision;
            fields.source = source;
            fields.tsOverride = ts;
            record(deviceId, fields);
        } catch (RuntimeException e) {
            warnFailure("external", e);
        }
    }

    /**
     * Accounts events dropped by a local sink (bounded queue overflow) in the
     * active run's dropped counter so it is visible in progress and summary.
     */
    public void recordDroppedEvents(String deviceId, int count, String source) {
        try {
            if (deviceId == null || count <= 0 || !isCapturingDevice(deviceId)) {
                return;
            }
            int safeCount = Math.min(count, 100000);
            synchronized (lock) {
                RunBuffer buffer = activeRuns.get(activeRunByDevice.get(deviceId));
                if (buffer != null && buffer.active && deviceId.equals(buffer.deviceId)) {
                    long updated = (long) buffer.dropped + safeCount;
                    buffer.dropped = updated > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) updated;
                } else {
                    PreRollBuffer preRoll = preRollByDevice.get(deviceId);
                    if (preRoll != null && preRoll.active && deviceId.equals(preRoll.deviceId)) {
                        long updated = (long) preRoll.dropped + safeCount;
                        preRoll.dropped = updated > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) updated;
                    }
                }
            }
        } catch (RuntimeException e) {
            warnFailure("dropped", e);
        }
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
                    if (!appendToRun(buffer, event, json)) {
                        return;
                    }
                    scheduleActivePersistLocked(buffer);
                    return;
                }
                PreRollBuffer preRoll = preRollByDevice.get(deviceId);
                if (preRoll != null && preRoll.active && deviceId.equals(preRoll.deviceId)) {
                    DeviceEvent event = buildEvent(preRoll.runId, deviceId, 0, ts, fields);
                    String json = serialize(event);
                    appendToPreRollLocked(preRoll, event, json, ts);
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

    private boolean appendToRun(RunBuffer buffer, DeviceEvent event, String json) {
        int bytes = utf8Length(json);
        if (bytes > maxEventBytes) {
            buffer.dropped++;
            return false;
        }
        while (!buffer.events.isEmpty()
                && (buffer.events.size() + 1 > maxEvents || buffer.bytes + bytes > maxEventBytes)) {
            StoredEvent removed = buffer.events.removeFirst();
            buffer.bytes -= removed.bytes;
            buffer.dropped++;
        }
        buffer.events.addLast(new StoredEvent(event, json, bytes));
        buffer.bytes += bytes;
        buffer.nextSeq = Math.max(buffer.nextSeq, event.getSeq() + 1);
        return true;
    }

    private void appendToPreRollLocked(PreRollBuffer preRoll, DeviceEvent event, String json, Instant ts) {
        int bytes = utf8Length(json);
        if (bytes > maxEventBytes) {
            preRoll.dropped++;
            return;
        }
        Instant now = now();
        Instant cutoff = preRollSeconds > 0 ? now.minusSeconds(preRollSeconds) : now;
        java.util.Iterator<StoredEvent> iterator = preRoll.events.iterator();
        while (iterator.hasNext()) {
            StoredEvent kept = iterator.next();
            if (kept.event.getTs() != null && kept.event.getTs().isBefore(cutoff)) {
                iterator.remove();
                preRoll.bytes -= kept.bytes;
                preRoll.dropped++;
            }
        }
        if (ts != null && ts.isBefore(cutoff)) {
            preRoll.dropped++;
            return;
        }
        while (!preRoll.events.isEmpty()
                && (preRoll.events.size() + 1 > preRollMaxEvents || preRoll.bytes + bytes > maxEventBytes)) {
            StoredEvent removed = preRoll.events.removeFirst();
            preRoll.bytes -= removed.bytes;
            preRoll.dropped++;
        }
        preRoll.events.addLast(new StoredEvent(event, json, bytes));
        preRoll.bytes += bytes;
    }

    private void mergePreRollLocked(RunBuffer buffer, PreRollBuffer preRoll, DiagnosticRun run) {
        Instant startedAt = run.getStartedAt() != null ? run.getStartedAt() : now();
        Instant cutoff = preRollSeconds > 0 ? startedAt.minusSeconds(preRollSeconds) : startedAt;
        buffer.dropped += preRoll.dropped;
        buffer.preRollDropped += preRoll.dropped;
        for (StoredEvent stored : preRoll.events) {
            DeviceEvent draft = stored.event;
            if (draft.getTs() != null && draft.getTs().isBefore(cutoff)) {
                buffer.dropped++;
                buffer.preRollDropped++;
                continue;
            }
            long seq = buffer.nextSeq;
            DeviceEvent event = copyWithRunAndSeq(draft, buffer.runId, seq);
            String json = serialize(event);
            if (appendToRun(buffer, event, json)) {
                buffer.preRollEvents++;
            }
        }
        preRoll.events.clear();
        preRoll.bytes = 0;
    }

    private List<DeviceEvent> materializePreRollLocked(PreRollBuffer preRoll) {
        List<DeviceEvent> events = new ArrayList<>(preRoll.events.size());
        long seq = 1;
        for (StoredEvent stored : preRoll.events) {
            events.add(copyWithRunAndSeq(stored.event, preRoll.runId, seq++));
        }
        return events;
    }

    private DeviceEvent copyWithRunAndSeq(DeviceEvent event, String runId, long seq) {
        return new DeviceEvent(event.getV(), seq, event.getTs(), runId, event.getDeviceId(), event.getStage(),
                event.getDomain(), event.getQtype(), event.getCname(), event.getResolver(), event.getIpVersion(),
                event.getAnswers(), event.getPort(), event.getTransport(), event.getLatencyMs(),
                event.getDecision(), event.getRule(), event.getSource(), event.getAvailability());
    }

    private void scheduleActivePersistLocked(RunBuffer buffer) {
        if (buffer.persistScheduled) {
            return;
        }
        buffer.persistScheduled = true;
        if (!enqueuePersistenceLocked(PersistRequest.active(buffer.runId, epoch))) {
            buffer.persistScheduled = false;
        }
    }

    private boolean enqueuePersistenceLocked(PersistRequest request) {
        if (queue.offer(request)) {
            pendingPersistenceTasks++;
            lock.notifyAll();
            return true;
        }
        PersistRequest dropped = null;
        java.util.Iterator<PersistRequest> iterator = queue.iterator();
        while (iterator.hasNext()) {
            PersistRequest queued = iterator.next();
            if (queued.kind == PersistRequest.KIND_ACTIVE) {
                iterator.remove();
                dropped = queued;
                break;
            }
        }
        if (dropped == null && request.kind == PersistRequest.KIND_ACTIVE) {
            // Active writes are coalescible: drop the incoming request instead of
            // evicting a final snapshot; the next event or final snapshot retries.
            persistenceQueueDropped.incrementAndGet();
            warnFailure("queue-full", null);
            return false;
        }
        if (dropped == null) {
            dropped = queue.poll();
        }
        if (dropped != null) {
            persistenceQueueDropped.incrementAndGet();
            if (pendingPersistenceTasks > 0) {
                pendingPersistenceTasks--;
            }
            accountDroppedRequestLocked(dropped);
            warnFailure("queue-full", null);
        }
        if (!queue.offer(request)) {
            persistenceQueueDropped.incrementAndGet();
            if (request.kind != PersistRequest.KIND_ACTIVE) {
                accountDroppedRequestLocked(request);
            }
            return false;
        }
        pendingPersistenceTasks++;
        lock.notifyAll();
        return true;
    }

    private void accountDroppedRequestLocked(PersistRequest dropped) {
        if (dropped.kind == PersistRequest.KIND_ACTIVE) {
            RunBuffer droppedBuffer = activeRuns.get(dropped.runId);
            if (droppedBuffer != null) {
                droppedBuffer.persistScheduled = false;
            }
            return;
        }
        FinishedMeta meta = finishedRuns.get(dropped.runId);
        if (meta != null) {
            if (dropped.kind == PersistRequest.KIND_FINAL_SNAPSHOT) {
                meta.events = 0;
                meta.dropped += dropped.retainCount;
            } else if (dropped.kind == PersistRequest.KIND_MARKER) {
                meta.events = Math.max(0, meta.events - 1);
                meta.dropped++;
            }
        }
    }

    private void processPersistRequest(PersistRequest request) {
        synchronized (writeLock) {
            if (request.kind == PersistRequest.KIND_ACTIVE) {
                processActivePersistRequest(request);
                return;
            }
            int kind = request.kind;
            List<String> batch;
            String markerJson = null;
            int retainCount;
            Instant expiresAt;
            String runId = request.runId;
            boolean hasFinishedMeta;
            synchronized (lock) {
                if (request.epoch != epoch) {
                    return;
                }
                hasFinishedMeta = finishedRuns.containsKey(runId);
                if (kind == PersistRequest.KIND_FINAL_SNAPSHOT) {
                    if (!hasFinishedMeta) {
                        return;
                    }
                    batch = request.snapshotJson;
                    retainCount = request.retainCount;
                    expiresAt = request.expiresAt;
                } else if (kind == PersistRequest.KIND_MARKER) {
                    batch = null;
                    markerJson = request.json;
                    retainCount = request.retainCount;
                    expiresAt = request.expiresAt;
                } else {
                    return;
                }
            }
            try {
                if (kind == PersistRequest.KIND_MARKER && !hasFinishedMeta
                        && store.find(runId).isEmpty()) {
                    return;
                }
                if (kind == PersistRequest.KIND_FINAL_SNAPSHOT) {
                    store.replaceEvents(runId, batch, expiresAt);
                } else {
                    store.appendEvents(runId, List.of(markerJson), retainCount, expiresAt);
                }
            } catch (RuntimeException e) {
                warnFailure("persist", e);
            }
        }
    }

    private void processActivePersistRequest(PersistRequest request) {
        String runId = request.runId;
        boolean firstBatch = true;
        int batches = 0;
        while (batches < MAX_PERSIST_BATCHES_PER_REQUEST) {
            List<String> batch = new ArrayList<>();
            long batchBytes = 0;
            long batchMaxSeq = 0;
            int retainCount;
            Instant expiresAt;
            synchronized (lock) {
                if (request.epoch != epoch) {
                    return;
                }
                RunBuffer buffer = activeRuns.get(runId);
                if (buffer == null) {
                    return;
                }
                if (firstBatch) {
                    buffer.persistScheduled = false;
                    firstBatch = false;
                }
                for (StoredEvent stored : buffer.events) {
                    long seq = stored.event.getSeq();
                    if (seq <= buffer.persistedSeq) {
                        continue;
                    }
                    if (!batch.isEmpty()
                            && (batch.size() >= MAX_PERSIST_BATCH_EVENTS
                            || batchBytes + stored.bytes > MAX_PERSIST_BATCH_BYTES)) {
                        break;
                    }
                    batch.add(stored.json);
                    batchBytes += stored.bytes;
                    batchMaxSeq = Math.max(batchMaxSeq, seq);
                }
                if (batch.isEmpty()) {
                    return;
                }
                retainCount = buffer.events.size();
                expiresAt = buffer.expiresAt;
            }
            try {
                store.appendEvents(runId, batch, retainCount, expiresAt);
            } catch (RuntimeException e) {
                warnFailure("persist", e);
                return;
            }
            synchronized (lock) {
                RunBuffer buffer = activeRuns.get(runId);
                if (buffer != null) {
                    buffer.persistedSeq = Math.max(buffer.persistedSeq, batchMaxSeq);
                }
            }
            batches++;
        }
        synchronized (lock) {
            if (request.epoch != epoch) {
                return;
            }
            RunBuffer buffer = activeRuns.get(runId);
            if (buffer != null && hasUnpersistedEventsLocked(buffer)) {
                scheduleActivePersistLocked(buffer);
            }
        }
    }

    private boolean hasUnpersistedEventsLocked(RunBuffer buffer) {
        for (StoredEvent stored : buffer.events) {
            if (stored.event.getSeq() > buffer.persistedSeq) {
                return true;
            }
        }
        return false;
    }

    private void runWorker() {
        while (running.get()) {
            try {
                PersistRequest request;
                synchronized (lock) {
                    // Queue polling must be serialized with enqueue/drop accounting
                    // (the enqueue path inspects/removes queued entries under lock).
                    request = queue.poll();
                    while (request == null && running.get()) {
                        lock.wait(200L);
                        request = queue.poll();
                    }
                }
                if (request != null) {
                    try {
                        processPersistRequest(request);
                    } finally {
                        synchronized (lock) {
                            if (pendingPersistenceTasks > 0) {
                                pendingPersistenceTasks--;
                            }
                            lock.notifyAll();
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                warnFailure("worker", t);
            }
        }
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
        final String json;
        final int bytes;

        StoredEvent(DeviceEvent event, String json, int bytes) {
            this.event = event;
            this.json = json;
            this.bytes = bytes;
        }
    }

    private static final class RunBuffer {
        final String runId;
        final String deviceId;
        final Deque<StoredEvent> events = new ArrayDeque<>();
        Instant expiresAt;
        long bytes;
        long nextSeq = 1;
        long persistedSeq;
        int dropped;
        int preRollEvents;
        int preRollDropped;
        boolean active = true;
        boolean persistScheduled;

        RunBuffer(String runId, String deviceId, Instant expiresAt) {
            this.runId = runId;
            this.deviceId = deviceId;
            this.expiresAt = expiresAt;
        }
    }

    private static final class PersistRequest {
        static final int KIND_ACTIVE = 0;
        static final int KIND_FINAL_SNAPSHOT = 1;
        static final int KIND_MARKER = 2;

        final int kind;
        final String runId;
        final long epoch;
        final List<String> snapshotJson;
        final String json;
        final int retainCount;
        final Instant expiresAt;

        private PersistRequest(int kind, String runId, long epoch, List<String> snapshotJson,
                               String json, int retainCount, Instant expiresAt) {
            this.kind = kind;
            this.runId = runId;
            this.epoch = epoch;
            this.snapshotJson = snapshotJson;
            this.json = json;
            this.retainCount = retainCount;
            this.expiresAt = expiresAt;
        }

        static PersistRequest active(String runId, long epoch) {
            return new PersistRequest(KIND_ACTIVE, runId, epoch, null, null, 0, null);
        }

        static PersistRequest finalSnapshot(String runId, long epoch, List<String> snapshotJson,
                                            int retainCount, Instant expiresAt) {
            return new PersistRequest(KIND_FINAL_SNAPSHOT, runId, epoch, snapshotJson, null,
                    retainCount, expiresAt);
        }

        static PersistRequest marker(String runId, long epoch, String json,
                                     int retainCount, Instant expiresAt) {
            return new PersistRequest(KIND_MARKER, runId, epoch, null, json, retainCount, expiresAt);
        }
    }

    private static final class FinishedMeta {
        long nextSeq;
        int events;
        int dropped;
        int preRollEvents;
        int preRollDropped;

        FinishedMeta(long nextSeq, int events, int dropped) {
            this.nextSeq = nextSeq;
            this.events = events;
            this.dropped = dropped;
        }
    }

    private static final class PreRollBuffer {
        final String runId;
        final String deviceId;
        final Deque<StoredEvent> events = new ArrayDeque<>();
        long bytes;
        int dropped;
        boolean active = true;

        PreRollBuffer(String runId, String deviceId) {
            this.runId = runId;
            this.deviceId = deviceId;
        }
    }

    /**
     * Honest pre-roll accounting: events merged from the pre-roll buffer (or
     * currently buffered while preparing) and pre-roll candidates dropped by
     * the time/event/byte caps or sink drops while preparing.
     */
    public static final class PreRollStats {
        private final int events;
        private final int dropped;

        public PreRollStats(int events, int dropped) {
            this.events = events;
            this.dropped = dropped;
        }

        public int getEvents() { return events; }
        public int getDropped() { return dropped; }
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
