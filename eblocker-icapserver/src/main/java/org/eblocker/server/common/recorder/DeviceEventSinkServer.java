package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.common.startup.SubSystemShutdown;
import org.eblocker.server.http.service.DeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Local-only Unix domain socket receiver for metadata-only events from
 * {@code eblocker-tls-forwarder} and {@code eblocker-quic-proxy} (P4.2).
 *
 * <p>Binds a 0600 socket below the runtime directory (no TCP port, no
 * unauthenticated HTTP filter). Every message is strictly validated by
 * {@link DeviceEventSinkValidator}; only events for a device with an active
 * {@code DEVICE_ANALYSIS} run are queued into the bounded ingest queue and
 * appended to the recorder. Everything else (no active run, unknown device,
 * malformed or content-like payloads) is dropped without logging payload
 * data. Ingest drops and sender-reported drops are accounted in the run's
 * dropped counter and therefore visible in progress/summary APIs.</p>
 *
 * <p>The server also publishes an atomic, 0600 active-run file containing
 * only device ids while a capture is active so the Go services stay inert
 * when no DEVICE_ANALYSIS run exists.</p>
 */
@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, initPriority = 15, allowUninitializedCalls = true)
public class DeviceEventSinkServer {

    public static final int QUEUE_CAPACITY = 1024;
    public static final int MAX_CONNECTIONS = 64;
    public static final long CONNECTION_TIMEOUT_MILLIS = 1000L;
    public static final long STATE_HEARTBEAT_INTERVAL_MILLIS = 2000L;
    public static final int MAX_MESSAGES_PER_SECOND_PER_SOURCE = 2000;

    private static final Logger log = LoggerFactory.getLogger(DeviceEventSinkServer.class);

    private final DeviceEventRecorder recorder;
    private final DeviceService deviceService;
    private final DeviceEventInstrumentationRegistry instrumentationRegistry;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Path socketPath;
    private final Path statePath;
    private final DeviceEventSinkValidator validator;
    private final BlockingQueue<IngestBatch> queue;
    private final Object lifecycleLock = new Object();
    private final Object stateLock = new Object();
    private final Map<String, RateWindow> rateWindows = new HashMap<>();
    private final AtomicLong receivedMessages = new AtomicLong();
    private final AtomicLong acceptedEvents = new AtomicLong();
    private final AtomicLong rejectedMessages = new AtomicLong();
    private final AtomicLong droppedQueue = new AtomicLong();
    private final AtomicLong ignoredMessages = new AtomicLong();
    private final AtomicLong rateLimited = new AtomicLong();
    private final AtomicLong heartbeats = new AtomicLong();
    private final AtomicLong startupFailures = new AtomicLong();
    private final Runnable captureStateListener = this::refreshStateFile;

    private volatile boolean running;
    private boolean started;
    private Selector selector;
    private ServerSocketChannel serverChannel;
    private Thread ioThread;
    private Thread workerThread;
    private ScheduledExecutorService stateScheduler;
    private final Map<SocketChannel, ConnectionState> connections = new HashMap<>();

    @Inject
    public DeviceEventSinkServer(DeviceEventRecorder recorder,
                                 DeviceService deviceService,
                                 DeviceEventInstrumentationRegistry instrumentationRegistry,
                                 ObjectMapper objectMapper,
                                 Clock clock,
                                 @Named("analysis.eventSink.socketPath") String socketPath,
                                 @Named("analysis.eventSink.statePath") String statePath) {
        this(recorder, deviceService, instrumentationRegistry, objectMapper, clock, socketPath, statePath,
                QUEUE_CAPACITY);
    }

    DeviceEventSinkServer(DeviceEventRecorder recorder,
                          DeviceService deviceService,
                          DeviceEventInstrumentationRegistry instrumentationRegistry,
                          ObjectMapper objectMapper,
                          Clock clock,
                          String socketPath,
                          String statePath,
                          int queueCapacity) {
        this.recorder = recorder;
        this.deviceService = deviceService;
        this.instrumentationRegistry = instrumentationRegistry;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.socketPath = Paths.get(socketPath);
        this.statePath = Paths.get(statePath);
        int safeCapacity = queueCapacity > 0 ? queueCapacity : QUEUE_CAPACITY;
        this.queue = new ArrayBlockingQueue<>(safeCapacity);
        this.validator = new DeviceEventSinkValidator(objectMapper);
    }

    @SubSystemInit
    public void init() {
        start();
    }

    @SubSystemShutdown
    public void shutdown() {
        stop();
    }

    public boolean start() {
        synchronized (lifecycleLock) {
            if (started) {
                return true;
            }
            try {
                ensureDirectory(socketPath.toAbsolutePath().getParent());
                ensureDirectory(statePath.toAbsolutePath().getParent());
                Files.deleteIfExists(socketPath);
                Files.deleteIfExists(statePath);
                serverChannel = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
                serverChannel.bind(UnixDomainSocketAddress.of(socketPath));
                serverChannel.configureBlocking(false);
                setPermissionsQuietly(socketPath, "rw-------");
                selector = Selector.open();
                serverChannel.register(selector, SelectionKey.OP_ACCEPT);
            } catch (IOException | RuntimeException e) {
                startupFailures.incrementAndGet();
                log.warn("Device event sink unavailable ({}); device analysis capture stays internal and TLS/QUIC sources report not_instrumented (startup failures: {})",
                        e.getClass().getSimpleName(), startupFailures.get());
                closeChannelsQuietly();
                deleteFilesQuietly();
                return false;
            }
            running = true;
            started = true;
            if (recorder != null) {
                recorder.setCaptureStateListener(captureStateListener);
            }
            stateScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "device-event-sink-state");
                t.setDaemon(true);
                return t;
            });
            ioThread = new Thread(this::runIoLoop, "device-event-sink-io");
            ioThread.setDaemon(true);
            workerThread = new Thread(this::runIngestWorker, "device-event-sink-ingest");
            workerThread.setDaemon(true);
            ioThread.start();
            workerThread.start();
            refreshStateFile();
            stateScheduler.scheduleWithFixedDelay(this::refreshStateFile,
                    STATE_HEARTBEAT_INTERVAL_MILLIS, STATE_HEARTBEAT_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
            return true;
        }
    }

    public void stop() {
        ScheduledExecutorService schedulerToStop;
        synchronized (lifecycleLock) {
            if (!started) {
                return;
            }
            started = false;
            running = false;
            if (recorder != null) {
                recorder.removeCaptureStateListener(captureStateListener);
            }
            schedulerToStop = stateScheduler;
            stateScheduler = null;
            closeChannelsQuietly();
            if (selector != null) {
                try {
                    selector.wakeup();
                } catch (RuntimeException ignored) {
                    // closing
                }
            }
            if (ioThread != null) {
                ioThread.interrupt();
            }
            if (workerThread != null) {
                workerThread.interrupt();
            }
        }
        if (schedulerToStop != null) {
            schedulerToStop.shutdownNow();
        }
        joinQuietly(ioThread);
        joinQuietly(workerThread);
        synchronized (lifecycleLock) {
            ioThread = null;
            workerThread = null;
            deleteFilesQuietly();
        }
    }

    public boolean isRunning() {
        synchronized (lifecycleLock) {
            return running;
        }
    }

    public Path getSocketPath() {
        return socketPath;
    }

    public Path getStatePath() {
        return statePath;
    }

    public long getReceivedMessages() {
        return receivedMessages.get();
    }

    public long getAcceptedEvents() {
        return acceptedEvents.get();
    }

    public long getRejectedMessages() {
        return rejectedMessages.get();
    }

    public long getDroppedQueue() {
        return droppedQueue.get();
    }

    public long getIgnoredMessages() {
        return ignoredMessages.get();
    }

    public long getRateLimited() {
        return rateLimited.get();
    }

    public long getHeartbeats() {
        return heartbeats.get();
    }

    public long getStartupFailures() {
        return startupFailures.get();
    }

    private void runIoLoop() {
        ByteBuffer buffer = ByteBuffer.allocate(4096);
        while (running) {
            try {
                selector.select(200L);
                Iterator<SelectionKey> keys = selector.selectedKeys().iterator();
                while (keys.hasNext()) {
                    SelectionKey key = keys.next();
                    keys.remove();
                    if (!key.isValid()) {
                        continue;
                    }
                    if (key.isAcceptable()) {
                        acceptConnection();
                    } else if (key.isReadable()) {
                        readConnection((SocketChannel) key.channel(), key, buffer);
                    }
                }
                expireConnections();
            } catch (IOException e) {
                if (running) {
                    log.debug("Device event sink I/O error ({})", e.getClass().getSimpleName());
                }
            } catch (RuntimeException e) {
                if (running) {
                    log.warn("Device event sink I/O failure ({})", e.getClass().getSimpleName());
                }
            }
        }
    }

    private void acceptConnection() throws IOException {
        SocketChannel channel;
        while ((channel = serverChannel.accept()) != null) {
            if (connections.size() >= MAX_CONNECTIONS) {
                closeQuietly(channel);
                rejectedMessages.incrementAndGet();
                continue;
            }
            channel.configureBlocking(false);
            channel.register(selector, SelectionKey.OP_READ);
            connections.put(channel, new ConnectionState(System.currentTimeMillis() + CONNECTION_TIMEOUT_MILLIS));
        }
    }

    private void readConnection(SocketChannel channel, SelectionKey key, ByteBuffer buffer) {
        ConnectionState state = connections.get(channel);
        if (state == null) {
            closeConnection(channel, key);
            return;
        }
        try {
            while (true) {
                buffer.clear();
                int read = channel.read(buffer);
                if (read > 0) {
                    if (state.size + read > DeviceEventSinkValidator.MAX_MESSAGE_BYTES) {
                        rejectedMessages.incrementAndGet();
                        closeConnection(channel, key);
                        return;
                    }
                    buffer.flip();
                    byte[] chunk = new byte[buffer.remaining()];
                    buffer.get(chunk);
                    state.bytes.write(chunk, 0, chunk.length);
                    state.size += chunk.length;
                } else if (read < 0) {
                    byte[] payload = state.bytes.toByteArray();
                    closeConnection(channel, key);
                    if (payload.length > 0) {
                        handlePayload(payload);
                    }
                    return;
                } else {
                    return;
                }
            }
        } catch (IOException e) {
            closeConnection(channel, key);
        }
    }

    private void expireConnections() {
        long now = System.currentTimeMillis();
        List<SocketChannel> expired = new ArrayList<>();
        for (Map.Entry<SocketChannel, ConnectionState> entry : connections.entrySet()) {
            if (now > entry.getValue().deadlineMillis) {
                expired.add(entry.getKey());
            }
        }
        for (SocketChannel channel : expired) {
            SelectionKey key = channel.keyFor(selector);
            closeConnection(channel, key);
        }
    }

    private void closeConnection(SocketChannel channel, SelectionKey key) {
        connections.remove(channel);
        if (key != null) {
            key.cancel();
        }
        closeQuietly(channel);
    }

    private void handlePayload(byte[] payload) {
        Instant now = Instant.now(clock);
        DeviceEventSinkMessage message;
        try {
            message = validator.parse(payload, now);
        } catch (DeviceEventSinkValidator.InvalidSinkMessageException e) {
            rejectedMessages.incrementAndGet();
            return;
        }
        receivedMessages.incrementAndGet();
        if (message.isHeartbeat()) {
            heartbeats.incrementAndGet();
            instrumentationRegistry.recordHeartbeat(message.getSource(), now.toEpochMilli());
            return;
        }
        if (!allowRate(message.getSource(), now.toEpochMilli())) {
            rateLimited.incrementAndGet();
            return;
        }
        String deviceId = resolveDeviceId(message);
        if (deviceId == null || recorder == null || !recorder.isCapturingDevice(deviceId)) {
            ignoredMessages.incrementAndGet();
            return;
        }
        IngestBatch batch = new IngestBatch(deviceId, message.getSource(), message.getDropped(), message.getEvents());
        if (!queue.offer(batch)) {
            droppedQueue.incrementAndGet();
            int dropped = message.getEvents().size() + message.getDropped();
            recorder.recordDroppedEvents(deviceId, dropped, message.getSource());
            return;
        }
    }

    private String resolveDeviceId(DeviceEventSinkMessage message) {
        if (message.getDeviceId() != null) {
            return message.getDeviceId();
        }
        if (message.getClientIp() == null || deviceService == null) {
            return null;
        }
        try {
            Device device = deviceService.getDeviceByIp(message.getClientIp());
            return device != null ? device.getId() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean allowRate(String source, long nowMillis) {
        synchronized (rateWindows) {
            RateWindow window = rateWindows.computeIfAbsent(source, k -> new RateWindow(nowMillis));
            if (nowMillis - window.windowStartMillis >= 1000L) {
                window.windowStartMillis = nowMillis;
                window.count = 0;
            }
            window.count++;
            return window.count <= MAX_MESSAGES_PER_SECOND_PER_SOURCE;
        }
    }

    private void runIngestWorker() {
        while (running) {
            try {
                IngestBatch batch = queue.poll(200L, TimeUnit.MILLISECONDS);
                if (batch == null) {
                    continue;
                }
                ingest(batch);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                log.warn("Device event sink ingest failure ({})", e.getClass().getSimpleName());
            }
        }
    }

    private void ingest(IngestBatch batch) {
        if (recorder == null) {
            return;
        }
        try {
            if (batch.dropped > 0) {
                recorder.recordDroppedEvents(batch.deviceId, batch.dropped, batch.source);
            }
            for (DeviceEventSinkMessage.Event event : batch.events) {
                recorder.recordExternalEvent(batch.deviceId, event.getStage(), event.getDomain(),
                        event.getPort(), event.getTransport(), event.getLatencyMs(), event.getDecision(),
                        batch.source, event.getTs());
                acceptedEvents.incrementAndGet();
            }
        } catch (RuntimeException e) {
            log.warn("Device event sink recorder failure ({})", e.getClass().getSimpleName());
        }
    }

    private void refreshStateFile() {
        if (!running) {
            return;
        }
        synchronized (stateLock) {
            if (!running) {
                return;
            }
            try {
                Set<String> active = recorder != null ? recorder.getActiveDeviceIds() : Collections.emptySet();
                if (active == null || active.isEmpty()) {
                    Files.deleteIfExists(statePath);
                    return;
                }
                List<String> sorted = new ArrayList<>(active);
                Collections.sort(sorted);
                Map<String, Object> document = new LinkedHashMap<>();
                document.put("v", 1);
                document.put("updatedAt", Instant.now(clock).toString());
                document.put("devices", sorted);
                byte[] bytes = objectMapper.writeValueAsBytes(document);
                Path dir = statePath.toAbsolutePath().getParent();
                ensureDirectory(dir);
                Path temp = Files.createTempFile(dir != null ? dir : Paths.get("."), ".device-analysis-", ".tmp");
                try {
                    setPermissionsQuietly(temp, "rw-------");
                    Files.write(temp, bytes);
                    setPermissionsQuietly(temp, "rw-------");
                    try {
                        Files.move(temp, statePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        Files.move(temp, statePath, StandardCopyOption.REPLACE_EXISTING);
                    }
                } finally {
                    Files.deleteIfExists(temp);
                }
            } catch (IOException | RuntimeException e) {
                log.debug("Device event sink state refresh failed ({})", e.getClass().getSimpleName());
            }
        }
    }

    private void closeChannelsQuietly() {
        for (SocketChannel channel : new ArrayList<>(connections.keySet())) {
            closeQuietly(channel);
        }
        connections.clear();
        if (serverChannel != null) {
            try {
                serverChannel.close();
            } catch (IOException ignored) {
                // closing
            }
            serverChannel = null;
        }
        if (selector != null) {
            try {
                selector.close();
            } catch (IOException ignored) {
                // closing
            }
            selector = null;
        }
    }

    private void deleteFilesQuietly() {
        try {
            Files.deleteIfExists(socketPath);
        } catch (IOException | RuntimeException ignored) {
            // best effort
        }
        try {
            Files.deleteIfExists(statePath);
        } catch (IOException | RuntimeException ignored) {
            // best effort
        }
    }

    /**
     * Ensures a parent directory exists without ever changing permissions of
     * an existing/shared directory (e.g. /run, cwd or /opt/eblocker-icap).
     * Production uses systemd {@code RuntimeDirectory=eblocker-icap}
     * (0700 icapd) for the default path; only a leaf directory actually
     * created by the sink gets 0700 applied, and the socket/state files are
     * always created 0600.
     */
    private void ensureDirectory(Path dir) throws IOException {
        if (dir == null) {
            return;
        }
        if (Files.exists(dir)) {
            if (!Files.isDirectory(dir)) {
                throw new IOException("device event sink parent is not a directory");
            }
            return;
        }
        if (dir.getNameCount() == 0) {
            throw new IOException("refusing filesystem root as device event sink parent");
        }
        Files.createDirectories(dir);
        setPermissionsQuietly(dir, "rwx------");
    }

    private void setPermissionsQuietly(Path path, String permissions) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions));
        } catch (IOException | RuntimeException ignored) {
            // best effort
        }
    }

    private static void closeQuietly(SocketChannel channel) {
        try {
            channel.close();
        } catch (IOException | RuntimeException ignored) {
            // closing
        }
    }

    private static void joinQuietly(Thread thread) {
        if (thread == null) {
            return;
        }
        try {
            thread.join(1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class ConnectionState {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final long deadlineMillis;
        int size;

        ConnectionState(long deadlineMillis) {
            this.deadlineMillis = deadlineMillis;
        }
    }

    private static final class IngestBatch {
        final String deviceId;
        final String source;
        final int dropped;
        final List<DeviceEventSinkMessage.Event> events;

        IngestBatch(String deviceId, String source, int dropped, List<DeviceEventSinkMessage.Event> events) {
            this.deviceId = deviceId;
            this.source = source;
            this.dropped = dropped;
            this.events = events;
        }
    }

    private static final class RateWindow {
        long windowStartMillis;
        int count;

        RateWindow(long nowMillis) {
            this.windowStartMillis = nowMillis;
        }
    }
}
