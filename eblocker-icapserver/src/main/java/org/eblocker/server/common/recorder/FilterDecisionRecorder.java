package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.executor.NamedRunnable;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.service.DeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Always-on, bounded, metadata-only recorder for personal-firewall filter
 * decisions (schema v1).
 *
 * <p>Unlike the run-scoped {@link DeviceEventRecorder}, this recorder keeps
 * events for all devices with {@code domainRecordingEnabled} independently of
 * Developer Mode or diagnostic runs, under {@code pf:decisions:*} Redis keys.
 * Recording is asynchronous, bounded (count/bytes per device, bounded queue)
 * and fail-open: no error can alter a filter decision. Events are dropped
 * oldest-first on storage cap pressure and drops are exposed through metadata
 * and the query API.</p>
 */
@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, initPriority = 5, allowUninitializedCalls = true)
public class FilterDecisionRecorder {

    public static final int DEFAULT_MAX_EVENTS = 5000;
    public static final int MAX_EVENTS_LIMIT = 50000;
    public static final long DEFAULT_MAX_EVENT_BYTES = 2097152L;
    public static final long MAX_EVENT_BYTES_LIMIT = 64L * 1024 * 1024;
    public static final int DEFAULT_QUEUE_CAPACITY = 1024;
    public static final int MAX_QUEUE_CAPACITY = 4096;
    public static final int DEFAULT_RING_EVENTS = 200;
    public static final int DEFAULT_BATCH_SIZE = 50;
    public static final long FLUSH_TIMEOUT_MILLIS = 5000L;

    private static final Logger log = LoggerFactory.getLogger(FilterDecisionRecorder.class);

    private final FilterDecisionStore store;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final int maxEvents;
    private final long maxEventBytes;
    private final int ringEvents;
    private final int batchSize;
    private final BlockingQueue<QueuedEvent> queue;
    private final Object lock = new Object();
    private final Object writeLock = new Object();
    private final Map<String, DeviceState> devices = new HashMap<>();
    private final Map<String, RetryEntry> retryByDevice = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicBoolean listenerRegistered = new AtomicBoolean();
    private final AtomicLong lastWarnAt = new AtomicLong();
    private final AtomicInteger suppressedWarnings = new AtomicInteger();
    private final Instant startedAt;
    private volatile DeviceService deviceService;
    private int pendingPersistenceTasks;

    @Inject
    public FilterDecisionRecorder(FilterDecisionStore store,
                                  ObjectMapper objectMapper,
                                  Clock clock,
                                  @Named("unlimitedCachePoolExecutor") Executor executor,
                                  @Named("domainRecorder.binLifetimeInSeconds") long retentionSeconds) {
        this(store, objectMapper, clock, executor, DEFAULT_MAX_EVENTS, DEFAULT_MAX_EVENT_BYTES,
                DEFAULT_QUEUE_CAPACITY, DEFAULT_RING_EVENTS, retentionSeconds, true);
    }

    /**
     * Test/ops constructor with explicit bounds. Production values come from
     * the injected defaults and the existing recorder lifetime property.
     */
    public FilterDecisionRecorder(FilterDecisionStore store,
                                  ObjectMapper objectMapper,
                                  Clock clock,
                                  Executor executor,
                                  int maxEvents,
                                  long maxEventBytes,
                                  int queueCapacity,
                                  int ringEvents,
                                  long retentionSeconds) {
        this(store, objectMapper, clock, executor, maxEvents, maxEventBytes,
                queueCapacity, ringEvents, retentionSeconds, true);
    }

    private FilterDecisionRecorder(FilterDecisionStore store,
                                   ObjectMapper objectMapper,
                                   Clock clock,
                                   Executor executor,
                                   int maxEvents,
                                   long maxEventBytes,
                                   int queueCapacity,
                                   int ringEvents,
                                   long retentionSeconds,
                                   boolean startWorker) {
        this.store = store;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.maxEvents = clampInt(maxEvents, DEFAULT_MAX_EVENTS, MAX_EVENTS_LIMIT);
        this.maxEventBytes = clampLong(maxEventBytes, DEFAULT_MAX_EVENT_BYTES, MAX_EVENT_BYTES_LIMIT);
        this.ringEvents = Math.min(clampInt(ringEvents, DEFAULT_RING_EVENTS, MAX_EVENTS_LIMIT), this.maxEvents);
        int capacity = clampInt(queueCapacity, DEFAULT_QUEUE_CAPACITY, MAX_QUEUE_CAPACITY);
        this.batchSize = Math.min(DEFAULT_BATCH_SIZE, capacity);
        this.queue = new ArrayBlockingQueue<>(capacity);
        this.startedAt = now();
        if (startWorker && executor != null) {
            try {
                executor.execute(new NamedRunnable("FilterDecisionRecorder", this::runWorker));
            } catch (RuntimeException e) {
                warnFailure("worker-start", e);
            }
        }
    }

    @Inject(optional = true)
    public void setDeviceService(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @SubSystemInit
    public void init() {
        DeviceService service = deviceService;
        if (service == null || !listenerRegistered.compareAndSet(false, true)) {
            return;
        }
        try {
            service.addListener(new DeviceService.DeviceChangeListener() {
                @Override
                public void onChange(Device device) {
                    // nothing to do
                }

                @Override
                public void onDelete(Device device) {
                    if (device != null) {
                        purgeDevice(device.getId());
                    }
                }

                @Override
                public void onReset(Device device) {
                    if (device != null) {
                        purgeDevice(device.getId());
                    }
                }
            });
        } catch (RuntimeException e) {
            listenerRegistered.set(false);
            throw e;
        }
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getRetentionStart() {
        return now().minusSeconds(store != null ? store.getRetentionSeconds() : 86400L);
    }

    public int getMaxEvents() {
        return maxEvents;
    }

    public long getMaxEventBytes() {
        return maxEventBytes;
    }

    public int getRingEvents() {
        return ringEvents;
    }

    /**
     * Records one filter decision check. Fast fail-open: invalid values or any
     * internal error never propagate to the caller and never include the
     * target in logs.
     */
    public void recordDecision(String deviceId, String target, String layer, String decision,
                               DeviceEventRule rule, String ruleScope, String source) {
        recordDecision(deviceId, target, layer, decision, rule, ruleScope, source, null);
    }

    /**
     * Records one filter decision check with an optional event kind (for
     * example {@code "connection"} for TLS/QUIC sink outcomes). The kind is
     * schema-validated; unknown kinds are rejected fail-open like any other
     * invalid event.
     */
    public void recordDecision(String deviceId, String target, String layer, String decision,
                               DeviceEventRule rule, String ruleScope, String source, String kind) {
        try {
            if (deviceId == null || deviceId.isEmpty()) {
                return;
            }
            DeviceState state = deviceState(deviceId);
            if (state == null) {
                return;
            }
            long observedGeneration;
            synchronized (lock) {
                if (!state.seqInitialized || devices.get(deviceId) != state) {
                    return;
                }
                observedGeneration = state.purgeGeneration;
            }
            if (!isDeviceRecordable(deviceId)) {
                return;
            }
            Instant ts = now();
            synchronized (lock) {
                DeviceState current = devices.get(deviceId);
                if (current != state || !current.seqInitialized
                        || current.purgeGeneration != observedGeneration) {
                    // Device purged/deleted while validating existence: never
                    // resurrect keys or ring entries after a purge.
                    return;
                }
                long seq = current.nextSeq++;
                FilterDecisionEvent event = new FilterDecisionEvent(FilterDecisionEvent.SCHEMA_VERSION,
                        seq, ts, deviceId, target, layer, source, decision, rule, ruleScope, kind);
                String json = serialize(event);
                int bytes = utf8Length(json);
                if (bytes > maxEventBytes) {
                    current.unflushedDropped++;
                    warnFailure("oversized", null);
                    return;
                }
                QueuedEvent queued = new QueuedEvent(current.epoch, event, json);
                if (!queue.offer(queued)) {
                    current.unflushedDropped++;
                    warnFailure("queue-full", null);
                    return;
                }
                pendingPersistenceTasks++;
                current.ring.addFirst(new StoredEvent(event, json, bytes));
                current.ringBytes += bytes;
                while (!current.ring.isEmpty()
                        && (current.ring.size() > ringEvents || current.ringBytes > maxEventBytes)) {
                    StoredEvent removed = current.ring.removeLast();
                    current.ringBytes -= removed.bytes;
                }
                lock.notifyAll();
            }
            return;
        } catch (RuntimeException e) {
            warnFailure("record", e);
        }
    }

    /**
     * Accounts events dropped before reaching the recorder (for example a local
     * event sink pre-queue overflow or sender-reported drop for a
     * recording-enabled device without an active analysis run). The count is
     * flushed into per-device metadata and exposed through coverage.dropped /
     * truncated without inventing an event.
     */
    public void recordDroppedEvents(String deviceId, int count) {
        try {
            if (deviceId == null || deviceId.isEmpty() || count <= 0) {
                return;
            }
            DeviceState state = deviceState(deviceId);
            if (state == null) {
                return;
            }
            long observedGeneration;
            synchronized (lock) {
                if (!state.seqInitialized || devices.get(deviceId) != state) {
                    return;
                }
                observedGeneration = state.purgeGeneration;
            }
            if (!isDeviceRecordable(deviceId)) {
                return;
            }
            int safeCount = Math.min(count, 100000);
            synchronized (lock) {
                DeviceState current = devices.get(deviceId);
                if (current != state || !current.seqInitialized
                        || current.purgeGeneration != observedGeneration) {
                    return;
                }
                long updated = (long) current.unflushedDropped + safeCount;
                current.unflushedDropped = Math.min(updated, (long) Integer.MAX_VALUE);
                QueuedEvent marker = new QueuedEvent(current.epoch, deviceId);
                if (queue.offer(marker)) {
                    pendingPersistenceTasks++;
                    lock.notifyAll();
                }
            }
        } catch (RuntimeException e) {
            warnFailure("dropped", e);
        }
    }

    /**
     * Optional production existence/state guard. When DeviceService is wired,
     * post-purge or race writes for deleted, disabled or recording-off devices
     * are rejected so queued sink batches can never recreate deleted-device
     * keys. Tests/ops without DeviceService keep the fail-open behavior where
     * explicit purge/re-add writes remain possible.
     */
    private boolean isDeviceRecordable(String deviceId) {
        DeviceService service = deviceService;
        if (service == null) {
            return true;
        }
        try {
            Device device = service.getDeviceById(deviceId);
            return device != null && device.isEnabled() && device.isDomainRecordingEnabled();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private DeviceState deviceState(String deviceId) {
        synchronized (lock) {
            DeviceState existing = devices.get(deviceId);
            if (existing != null && existing.seqInitialized) {
                return existing;
            }
        }
        FilterDecisionStore.Bootstrap bootstrap = null;
        try {
            if (store != null) {
                bootstrap = store.loadBootstrap(deviceId);
            }
        } catch (RuntimeException e) {
            warnFailure("seq-bootstrap", e);
            bootstrap = null;
        }
        boolean bootstrapFailed = bootstrap == null || bootstrap.failed;
        synchronized (lock) {
            DeviceState state = devices.get(deviceId);
            if (state == null) {
                state = new DeviceState(deviceId);
                devices.put(deviceId, state);
            }
            if (!state.seqInitialized) {
                if (!bootstrapFailed) {
                    state.epoch = Math.max(state.epoch, bootstrap.epoch);
                    state.nextSeq = Math.max(1L, bootstrap.maxSeq + 1);
                } else {
                    // Keep persistence possible even after a failed bootstrap:
                    // a time-based epoch is greater than any small persisted
                    // counter epoch, so the store guard cannot silently drop
                    // all future appends.
                    long fallback = Math.max(1L, now().toEpochMilli());
                    state.epoch = Math.max(state.epoch, fallback);
                    state.nextSeq = fallback;
                }
                state.seqInitialized = true;
            }
            return state;
        }
    }

    public boolean flush() {
        return flush(FLUSH_TIMEOUT_MILLIS);
    }

    public boolean flush(long timeoutMillis) {
        long timeout = Math.max(1L, timeoutMillis);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        synchronized (lock) {
            while (pendingPersistenceTasks > 0 || !retryByDevice.isEmpty()) {
                long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0) {
                    return false;
                }
                try {
                    TimeUnit.NANOSECONDS.timedWait(lock, Math.min(remainingNanos, TimeUnit.MILLISECONDS.toNanos(200L)));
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
     * Clears all in-memory and persisted events for one deleted device. A
     * stale queued batch cannot resurrect keys after this call.
     */
    public void purgeDevice(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return;
        }
        try {
            synchronized (writeLock) {
                synchronized (lock) {
                    DeviceState state = devices.computeIfAbsent(deviceId, DeviceState::new);
                    state.purgeGeneration++;
                    state.epoch++;
                    state.ring.clear();
                    state.ringBytes = 0;
                    state.unflushedDropped = 0;
                }
                retryByDevice.remove(deviceId);
                if (store != null) {
                    store.deleteDevice(deviceId);
                }
                synchronized (lock) {
                    lock.notifyAll();
                }
            }
        } catch (RuntimeException e) {
            warnFailure("purge", e);
        }
    }

    /**
     * Returns retained events for one device newest-first within the given
     * window, merging the in-memory latest chunk with Redis without duplicate
     * sequence numbers.
     */
    public DeviceReadResult readDeviceEvents(String deviceId, Instant from, Instant to, int maxEvents) {
        if (deviceId == null || deviceId.isEmpty()) {
            return new DeviceReadResult(Collections.emptyList(), null, false, false, 0);
        }
        int safeMax = Math.max(1, maxEvents);
        List<FilterDecisionEvent> ringSnapshot = new ArrayList<>();
        long localDropped;
        synchronized (lock) {
            DeviceState state = devices.get(deviceId);
            if (state != null) {
                for (StoredEvent stored : state.ring) {
                    ringSnapshot.add(stored.event);
                }
                localDropped = state.unflushedDropped;
            } else {
                localDropped = 0;
            }
        }
        FilterDecisionStore.ReadResult stored = store != null
                ? store.readEvents(deviceId, from, to, safeMax)
                : new FilterDecisionStore.ReadResult(Collections.emptyList(), null, true, false);
        Map<Long, FilterDecisionEvent> bySeq = new LinkedHashMap<>();
        for (FilterDecisionEvent event : stored.events) {
            if (event != null) {
                bySeq.put(event.getSeq(), event);
            }
        }
        for (FilterDecisionEvent event : ringSnapshot) {
            if (event == null) {
                continue;
            }
            if (from != null && event.getTs() != null && event.getTs().isBefore(from)) {
                continue;
            }
            if (to != null && event.getTs() != null && event.getTs().isAfter(to)) {
                continue;
            }
            bySeq.putIfAbsent(event.getSeq(), event);
        }
        List<FilterDecisionEvent> merged = new ArrayList<>(bySeq.values());
        merged.sort((a, b) -> {
            int cmp = compareInstantDesc(a.getTs(), b.getTs());
            if (cmp != 0) {
                return cmp;
            }
            return Long.compare(b.getSeq(), a.getSeq());
        });
        Instant retentionCutoff = now().minusSeconds(
                store != null ? store.getRetentionSeconds() : 86400L);
        merged.removeIf(event -> event.getTs() == null || event.getTs().isBefore(retentionCutoff));
        boolean truncated = stored.truncated;
        if (merged.size() > safeMax) {
            merged = new ArrayList<>(merged.subList(0, safeMax));
            truncated = true;
        }
        long metaDropped = stored.meta != null ? stored.meta.dropped : 0L;
        Instant firstEventAt = stored.meta != null ? stored.meta.firstEventAt : null;
        if (firstEventAt == null) {
            for (FilterDecisionEvent event : ringSnapshot) {
                if (event != null && event.getTs() != null
                        && (firstEventAt == null || event.getTs().isBefore(firstEventAt))) {
                    firstEventAt = event.getTs();
                }
            }
        }
        DeviceCoverage coverage = new DeviceCoverage(stored.failed, metaDropped + localDropped,
                truncated, firstEventAt, localDropped);
        return new DeviceReadResult(merged, coverage, stored.failed, truncated,
                metaDropped + localDropped);
    }

    /**
     * Earliest retained event time across the given devices, or the recorder
     * ingestion start when no older persisted/ring event exists. This is the
     * coverage start exposed to the query API (no backfill).
     */
    public Instant getDecisionStart(Collection<String> deviceIds) {
        Instant start = startedAt;
        if (deviceIds == null) {
            return start;
        }
        for (String deviceId : deviceIds) {
            if (deviceId == null) {
                continue;
            }
            DeviceState state;
            synchronized (lock) {
                state = devices.get(deviceId);
                if (state != null) {
                    for (StoredEvent stored : state.ring) {
                        Instant ts = stored.event.getTs();
                        if (ts != null && ts.isBefore(start)) {
                            start = ts;
                        }
                    }
                }
            }
            if (store != null) {
                try {
                    FilterDecisionStore.Meta meta = store.getMeta(deviceId);
                    if (meta != null && meta.firstEventAt != null && meta.firstEventAt.isBefore(start)) {
                        start = meta.firstEventAt;
                    }
                } catch (RuntimeException e) {
                    warnFailure("decision-start", e);
                }
            }
        }
        return start;
    }

    public DeviceCoverage getDeviceCoverage(String deviceId) {
        long localDropped = 0;
        synchronized (lock) {
            DeviceState state = devices.get(deviceId);
            if (state != null) {
                localDropped = state.unflushedDropped;
            }
        }
        FilterDecisionStore.Meta meta = store != null ? store.getMeta(deviceId) : null;
        return new DeviceCoverage(false, (meta != null ? meta.dropped : 0L) + localDropped,
                false, meta != null ? meta.firstEventAt : null, localDropped);
    }

    private void processBatch(List<QueuedEvent> batch, boolean retryBatch) {
        Map<String, List<QueuedEvent>> byDevice = new LinkedHashMap<>();
        for (QueuedEvent queued : batch) {
            if (queued == null) {
                continue;
            }
            String deviceId = queued.event != null ? queued.event.getDeviceId() : queued.deviceId;
            if (deviceId == null || deviceId.isEmpty()) {
                continue;
            }
            byDevice.computeIfAbsent(deviceId, key -> new ArrayList<>()).add(queued);
        }
        synchronized (writeLock) {
            for (Map.Entry<String, List<QueuedEvent>> entry : byDevice.entrySet()) {
                String deviceId = entry.getKey();
                List<QueuedEvent> queuedEvents = entry.getValue();
                long epoch;
                long unflushedDropped;
                synchronized (lock) {
                    DeviceState state = devices.get(deviceId);
                    if (state == null || !state.seqInitialized) {
                        continue;
                    }
                    epoch = state.epoch;
                    unflushedDropped = state.unflushedDropped;
                }
                TreeMap<Long, FilterDecisionEvent> eventsBySeq = new TreeMap<>();
                RetryEntry retry = retryByDevice.remove(deviceId);
                if (retry != null && retry.epoch == epoch) {
                    for (FilterDecisionEvent event : retry.events) {
                        if (event != null) {
                            eventsBySeq.put(event.getSeq(), event);
                        }
                    }
                }
                for (QueuedEvent queued : queuedEvents) {
                    if (queued.epoch != epoch || queued.event == null) {
                        continue;
                    }
                    eventsBySeq.put(queued.event.getSeq(), queued.event);
                }
                if (eventsBySeq.isEmpty() && unflushedDropped == 0) {
                    continue;
                }
                List<FilterDecisionEvent> ordered = new ArrayList<>(eventsBySeq.values());
                long droppedDelta = unflushedDropped;
                try {
                    if (store != null) {
                        store.appendBatch(deviceId, epoch, ordered, maxEvents, maxEventBytes,
                                droppedDelta, now());
                    }
                    synchronized (lock) {
                        DeviceState state = devices.get(deviceId);
                        if (state != null && state.epoch == epoch) {
                            state.unflushedDropped = Math.max(0, state.unflushedDropped - droppedDelta);
                        }
                    }
                } catch (RuntimeException e) {
                    warnFailure("persist", e);
                    if (!retryBatch) {
                        RetryEntry next = new RetryEntry(epoch, new ArrayList<>(eventsBySeq.values()));
                        RetryEntry existing = retryByDevice.get(deviceId);
                        if (existing != null && existing.epoch == epoch) {
                            TreeMap<Long, FilterDecisionEvent> merged = new TreeMap<>();
                            for (FilterDecisionEvent event : existing.events) {
                                if (event != null) {
                                    merged.put(event.getSeq(), event);
                                }
                            }
                            for (FilterDecisionEvent event : next.events) {
                                if (event != null) {
                                    merged.put(event.getSeq(), event);
                                }
                            }
                            next = new RetryEntry(epoch, new ArrayList<>(merged.values()));
                        }
                        if (next.events.size() > maxEvents) {
                            int overflow = next.events.size() - maxEvents;
                            next = new RetryEntry(epoch, new ArrayList<>(
                                    next.events.subList(overflow, next.events.size())));
                            synchronized (lock) {
                                DeviceState state = devices.get(deviceId);
                                if (state != null && state.epoch == epoch) {
                                    state.unflushedDropped += overflow;
                                }
                            }
                        }
                        if (!next.events.isEmpty()) {
                            retryByDevice.put(deviceId, next);
                        }
                    } else {
                        retryByDevice.put(deviceId, new RetryEntry(epoch,
                                new ArrayList<>(eventsBySeq.values())));
                    }
                }
            }
        }
    }

    private void runWorker() {
        while (true) {
            try {
                List<QueuedEvent> batch = new ArrayList<>();
                synchronized (lock) {
                    while (queue.isEmpty() && retryByDevice.isEmpty() && running.get()) {
                        lock.wait(200L);
                    }
                    if (queue.isEmpty() && retryByDevice.isEmpty() && !running.get()) {
                        return;
                    }
                    if (!queue.isEmpty()) {
                        QueuedEvent first = queue.poll();
                        if (first != null) {
                            batch.add(first);
                        }
                        queue.drainTo(batch, Math.max(0, batchSize - batch.size()));
                    }
                }
                if (!batch.isEmpty()) {
                    try {
                        processBatch(batch, false);
                    } finally {
                        synchronized (lock) {
                            pendingPersistenceTasks = Math.max(0, pendingPersistenceTasks - batch.size());
                            lock.notifyAll();
                        }
                    }
                    continue;
                }
                if (!retryByDevice.isEmpty() && running.get()) {
                    synchronized (lock) {
                        lock.wait(200L);
                    }
                    List<QueuedEvent> retryBatch = new ArrayList<>();
                    for (Map.Entry<String, RetryEntry> entry : new ArrayList<>(retryByDevice.entrySet())) {
                        RetryEntry retry = entry.getValue();
                        if (retry == null) {
                            continue;
                        }
                        for (FilterDecisionEvent event : retry.events) {
                            if (event != null) {
                                retryBatch.add(new QueuedEvent(retry.epoch, event, serialize(event)));
                            }
                        }
                    }
                    if (!retryBatch.isEmpty()) {
                        synchronized (lock) {
                            pendingPersistenceTasks++;
                        }
                        try {
                            processBatch(retryBatch, true);
                        } finally {
                            synchronized (lock) {
                                pendingPersistenceTasks = Math.max(0, pendingPersistenceTasks - 1);
                                lock.notifyAll();
                            }
                        }
                    }
                    continue;
                }
                if (!running.get() && queue.isEmpty()) {
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                warnFailure("worker", t);
            }
        }
    }

    private String serialize(FilterDecisionEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            throw new IllegalStateException("Decision event serialization failed", e);
        }
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    private static int clampInt(int value, int defaultValue, int max) {
        if (value <= 0) {
            return defaultValue;
        }
        return Math.min(value, max);
    }

    private static long clampLong(long value, long defaultValue, long max) {
        if (value <= 0) {
            return defaultValue;
        }
        return Math.min(value, max);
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

    private static int utf8Length(String value) {
        return value != null ? value.getBytes(StandardCharsets.UTF_8).length : 0;
    }

    private void warnFailure(String kind, Throwable e) {
        long now = System.currentTimeMillis();
        long last = lastWarnAt.get();
        if (now - last >= 60_000L && lastWarnAt.compareAndSet(last, now)) {
            int suppressed = suppressedWarnings.getAndSet(0);
            log.warn("Filter decision recorder {} failed ({}); further warnings suppressed for 60s",
                    kind, e != null ? e.getClass().getSimpleName() : "unknown");
            if (suppressed > 0) {
                log.debug("Filter decision recorder suppressed {} warnings", suppressed);
            }
        } else {
            suppressedWarnings.incrementAndGet();
        }
    }

    private static final class DeviceState {
        final String deviceId;
        long epoch;
        long purgeGeneration;
        long nextSeq;
        boolean seqInitialized;
        long unflushedDropped;
        long ringBytes;
        final Deque<StoredEvent> ring = new ArrayDeque<>();

        DeviceState(String deviceId) {
            this.deviceId = deviceId;
        }
    }

    private static final class StoredEvent {
        final FilterDecisionEvent event;
        final String json;
        final int bytes;

        StoredEvent(FilterDecisionEvent event, String json, int bytes) {
            this.event = event;
            this.json = json;
            this.bytes = bytes;
        }
    }

    private static final class QueuedEvent {
        final long epoch;
        final FilterDecisionEvent event;
        final String json;
        final String deviceId;

        QueuedEvent(long epoch, FilterDecisionEvent event, String json) {
            this.epoch = epoch;
            this.event = event;
            this.json = json;
            this.deviceId = event != null ? event.getDeviceId() : null;
        }

        QueuedEvent(long epoch, String deviceId) {
            this.epoch = epoch;
            this.event = null;
            this.json = null;
            this.deviceId = deviceId;
        }
    }

    private static final class RetryEntry {
        final long epoch;
        final List<FilterDecisionEvent> events;

        RetryEntry(long epoch, List<FilterDecisionEvent> events) {
            this.epoch = epoch;
            this.events = events;
        }
    }

    public static final class DeviceCoverage {
        public final boolean storeFailed;
        public final long dropped;
        public final boolean truncated;
        public final Instant firstEventAt;
        public final long localDropped;

        public DeviceCoverage(boolean storeFailed, long dropped, boolean truncated,
                              Instant firstEventAt, long localDropped) {
            this.storeFailed = storeFailed;
            this.dropped = dropped;
            this.truncated = truncated;
            this.firstEventAt = firstEventAt;
            this.localDropped = localDropped;
        }
    }

    public static final class DeviceReadResult {
        public final List<FilterDecisionEvent> events;
        public final DeviceCoverage coverage;
        public final boolean storeFailed;
        public final boolean truncated;
        public final long dropped;

        public DeviceReadResult(List<FilterDecisionEvent> events, DeviceCoverage coverage,
                                boolean storeFailed, boolean truncated, long dropped) {
            this.events = events != null ? Collections.unmodifiableList(events) : Collections.emptyList();
            this.coverage = coverage;
            this.storeFailed = storeFailed;
            this.truncated = truncated;
            this.dropped = dropped;
        }
    }
}
