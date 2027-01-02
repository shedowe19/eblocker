package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunProgress;
import org.eblocker.server.common.diagnostics.DiagnosticRunState;
import org.eblocker.server.common.diagnostics.DiagnosticRunStore;
import org.eblocker.server.http.service.DeviceService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeviceEventSinkServerTest {

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    @TempDir
    Path tempDir;

    private ObjectMapper mapper;
    private MutableClock clock;
    private DiagnosticRunStore store;
    private DeviceEventRecorder recorder;
    private ExecutorService recorderExecutor;
    private FilterDecisionStore decisionStore;
    private FilterDecisionRecorder decisionRecorder;
    private ExecutorService decisionExecutor;
    private DeviceService deviceService;
    private DeviceEventInstrumentationRegistry registry;
    private DeviceEventSinkServer server;
    private Path socketPath;
    private Path statePath;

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
        clock = new MutableClock(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        store = new DiagnosticRunStore(pool, mapper);
        recorderExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-sink-test-recorder");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(store, mapper, clock, recorderExecutor, 5000, 2097152L, 500, 120L);
        registry = new DeviceEventInstrumentationRegistry(clock);
        recorder.setInstrumentationRegistry(registry);
        decisionStore = new FilterDecisionStore(pool, mapper, 86400L);
        decisionExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "device-event-sink-test-decisions");
            t.setDaemon(true);
            return t;
        });
        decisionRecorder = new FilterDecisionRecorder(decisionStore, mapper, clock, decisionExecutor,
                5000, 2097152L, 500, 200, 86400L);
        deviceService = mock(DeviceService.class);
        Device device = new Device();
        device.setId("device-1");
        device.setIpAddresses(List.of(IpAddress.parse("203.0.113.5")));
        when(deviceService.getDeviceByIp(IpAddress.parse("203.0.113.5"))).thenReturn(device);
        when(deviceService.getDeviceById("device-1")).thenReturn(device);
        socketPath = tempDir.resolve("device-events.sock");
        statePath = tempDir.resolve("device-analysis-active.json");
        server = new DeviceEventSinkServer(recorder, deviceService, registry, mapper, clock,
                socketPath.toString(), statePath.toString());
        server.setFilterDecisionRecorder(decisionRecorder);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
        if (recorder != null) {
            recorder.shutdown();
        }
        if (recorderExecutor != null) {
            recorderExecutor.shutdownNow();
        }
        if (decisionRecorder != null) {
            decisionRecorder.shutdown();
        }
        if (decisionExecutor != null) {
            decisionExecutor.shutdownNow();
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    private DiagnosticRun activeRun(String runId, String deviceId) {
        DiagnosticRun run = new DiagnosticRun();
        run.setId(runId);
        run.setTool("DEVICE_ANALYSIS");
        run.setDeviceId(deviceId);
        run.setState(DiagnosticRunState.RUNNING);
        run.setStartedAt(clock.instant());
        run.setEndsAt(clock.instant().plusSeconds(600));
        run.setExpiresAt(clock.instant().plusSeconds(4200));
        run.setProgress(new DiagnosticRunProgress(0, 0));
        return run;
    }

    private void send(String json) throws IOException {
        send(socketPath, json);
    }

    private void send(Path targetSocket, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        try (var channel = java.nio.channels.SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(UnixDomainSocketAddress.of(targetSocket));
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
        }
    }

    private void waitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10L);
        }
        assertTrue(condition.getAsBoolean(), "condition not reached in time");
    }

    private String eventJson(String attributionField, String attribution, String stage, String domain,
                             String transport, String decision, String extra) {
        String domainPart = domain != null ? ",\"domain\":\"" + domain + "\"" : "";
        return "{\"v\":1,\"source\":\"" + ("deviceId".equals(attributionField) ? "tls-forwarder" : "quic-proxy")
                + "\",\"" + attributionField + "\":\"" + attribution + "\""
                + (extra != null ? "," + extra : "") + ",\"events\":[{"
                + "\"ts\":\"" + clock.instant().toString() + "\",\"stage\":\"" + stage + "\""
                + domainPart + ",\"port\":443,\"transport\":\"" + transport
                + "\",\"latencyMs\":17,\"decision\":\"" + decision + "\"}]}";
    }

    @Test
    void ingestsTlsAndQuicMetadataOnlyOverLocalSocketAndCleansRegistration() throws Exception {
        assertTrue(server.start());
        assertFalse(Files.exists(statePath), "no state file before a run starts");
        assertTrue(Files.exists(socketPath));
        assertFalse(Files.isDirectory(socketPath));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(socketPath)));

        DiagnosticRun run = activeRun("run-sink-0000000000000000000001", "device-1");
        recorder.onRunStarted(run);
        assertTrue(Files.exists(statePath), "active-run registration published synchronously");
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(statePath)));
        JsonNode state = mapper.readTree(Files.readAllBytes(statePath));
        assertEquals(1, state.get("v").intValue());
        assertEquals("device-1", state.get("devices").get(0).asText());
        assertEquals(1, state.get("devices").size());

        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "music.example", "tcp", "ok", null));
        send(eventJson("clientIp", "203.0.113.5", "QUIC", "video.example", "quic", "allowed", null));
        waitUntil(() -> recorder.listAllEvents(run).size() == 2);

        List<DeviceEvent> events = recorder.listAllEvents(run);
        DeviceEvent tls = events.stream().filter(e -> e.getStage() == DeviceEventStage.TLS_HANDSHAKE)
                .findFirst().orElseThrow();
        assertEquals("device-1", tls.getDeviceId());
        assertEquals("music.example", tls.getDomain());
        assertEquals(443, tls.getPort());
        assertEquals("tcp", tls.getTransport());
        assertEquals(17L, tls.getLatencyMs());
        assertEquals("ok", tls.getDecision());
        assertEquals("tls-forwarder", tls.getSource());
        assertNull(tls.getRule());
        DeviceEvent quic = events.stream().filter(e -> e.getStage() == DeviceEventStage.QUIC)
                .findFirst().orElseThrow();
        assertEquals("device-1", quic.getDeviceId());
        assertEquals("video.example", quic.getDomain());
        assertEquals("quic", quic.getTransport());
        assertEquals("allowed", quic.getDecision());
        assertEquals("quic-proxy", quic.getSource());
        assertEquals("measured", DeviceEventRecorder.availabilityFor(0,
                Set.of(DeviceEventStage.TLS_HANDSHAKE, DeviceEventStage.QUIC),
                recorder.getInstrumentedStages()).stream()
                .filter(a -> a.getStage() == DeviceEventStage.TLS_HANDSHAKE)
                .findFirst().orElseThrow().getAvailability().getValue());

        assertTrue(recorder.flush());
        List<String> raw = store.listEventJson(run.getId());
        assertEquals(2, raw.size());
        for (String json : raw) {
            assertFalse(json.contains("203.0.113.5"), "client IP must never be persisted");
            assertFalse(json.contains("clientIp"));
            assertFalse(json.contains("path"));
            assertFalse(json.contains("query"));
            assertFalse(json.contains("cookie"));
        }

        recorder.onRunFinished(run);
        assertFalse(Files.exists(statePath), "registration file removed when no active run remains");

        server.stop();
        assertFalse(Files.exists(socketPath), "socket cleaned up on shutdown");
        assertFalse(Files.exists(statePath));
    }

    @Test
    void heartbeatsDriveConditionalStageAvailabilityNoDataMeasuredAndNotInstrumented() throws Exception {
        assertTrue(server.start());
        DiagnosticRun run = activeRun("run-sink-0000000000000000000002", "device-1");
        recorder.onRunStarted(run);

        DeviceEventQueryResult before = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(before, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(before, DeviceEventStage.QUIC));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(before, DeviceEventStage.DNS_CNAME));

        send("{\"v\":1,\"source\":\"quic-proxy\",\"type\":\"heartbeat\"}");
        waitUntil(() -> server.getHeartbeats() == 1);
        DeviceEventQueryResult quicOnly = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED,
                availabilityOf(quicOnly, DeviceEventStage.TLS_HANDSHAKE),
                "quic-proxy-only heartbeat must not claim TCP TLS_HANDSHAKE coverage");
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(quicOnly, DeviceEventStage.QUIC));

        send("{\"v\":1,\"source\":\"tls-forwarder\",\"type\":\"heartbeat\"}");
        waitUntil(() -> server.getHeartbeats() == 2);
        DeviceEventQueryResult registered = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(registered, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(registered, DeviceEventStage.QUIC));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(registered, DeviceEventStage.DNS_CNAME));

        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "example.com", "tcp", "ok", null));
        waitUntil(() -> recorder.listAllEvents(run).size() == 1);
        DeviceEventQueryResult measured = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.MEASURED, availabilityOf(measured, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NO_DATA, availabilityOf(measured, DeviceEventStage.QUIC));

        clock.advanceSeconds(11);
        DeviceEventQueryResult stale = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(DeviceEventAvailability.MEASURED, availabilityOf(stale, DeviceEventStage.TLS_HANDSHAKE));
        assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, availabilityOf(stale, DeviceEventStage.QUIC));
        DeviceEventInstrumentationRegistry fresh = new DeviceEventInstrumentationRegistry(clock);
        fresh.recordHeartbeat("quic-proxy", clock.millis());
        assertTrue(fresh.isSourceRegistered("quic-proxy", clock.millis() + 10_000L));
        assertFalse(fresh.isSourceRegistered("quic-proxy", clock.millis() + 10_001L));
    }

    @Test
    void dropsInactiveUnknownAndInvalidMessagesWithoutLeakingOrRecording() throws Exception {
        assertTrue(server.start());
        DiagnosticRun run = activeRun("run-sink-0000000000000000000003", "device-1");
        recorder.onRunStarted(run);

        send(eventJson("deviceId", "device-2", "TLS_HANDSHAKE", "other.example", "tcp", "ok", null));
        send(eventJson("clientIp", "198.51.100.9", "QUIC", "unknown.example", "quic", "allowed", null));
        send("{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":["
                + "{\"ts\":\"" + clock.instant() + "\",\"stage\":\"TLS_HANDSHAKE\","
                + "\"domain\":\"example.com/SECRET?token=1\",\"port\":443,\"transport\":\"tcp\",\"decision\":\"ok\"}]}");
        send("not json");
        waitUntil(() -> server.getIgnoredMessages() == 2 && server.getRejectedMessages() == 2);
        Thread.sleep(100L);
        assertTrue(recorder.listAllEvents(run).isEmpty());
        assertEquals(0, server.getAcceptedEvents());
    }

    @Test
    void senderReportedAndIngestQueueDropsAreVisibleInProgressAndSummary() throws Exception {
        assertTrue(server.start());
        DiagnosticRun run = activeRun("run-sink-0000000000000000000004", "device-1");
        recorder.onRunStarted(run);
        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "example.com", "tcp", "ok", "\"dropped\":3"));
        waitUntil(() -> {
            DiagnosticRunProgress progress = recorder.getProgress(run.getId());
            return progress != null && progress.getEvents() == 1 && progress.getDropped() == 3;
        });
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(3, result.getDropped());
        assertTrue(result.getAvailability().stream().anyMatch(a ->
                a.getStage() == DeviceEventStage.SYSTEM
                        && a.getAvailability() == DeviceEventAvailability.DROPPED
                        && Integer.valueOf(3).equals(a.getCount())));
    }

    @Test
    void boundedIngestQueueOverflowAccountsDropsAndNeverBlocksSocket() throws Exception {
        DeviceEventRecorder mockRecorder = mock(DeviceEventRecorder.class);
        when(mockRecorder.isCapturingDevice("device-1")).thenReturn(true);
        when(mockRecorder.getActiveDeviceIds()).thenReturn(Set.of("device-1"));
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(inv -> {
            entered.countDown();
            release.await(5, TimeUnit.SECONDS);
            return null;
        }).when(mockRecorder).recordExternalEvent(anyString(), any(), any(), any(), any(), any(), anyString(),
                anyString(), any());
        DeviceEventInstrumentationRegistry mockRegistry = new DeviceEventInstrumentationRegistry(clock);
        Path sock = tempDir.resolve("overflow.sock");
        Path st = tempDir.resolve("overflow.json");
        DeviceEventSinkServer small = new DeviceEventSinkServer(mockRecorder, deviceService, mockRegistry, mapper,
                clock, sock.toString(), st.toString(), 1);
        try {
            assertTrue(small.start());
            String msg = eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "example.com", "tcp", "ok", null);
            byte[] bytes = msg.getBytes(StandardCharsets.UTF_8);
            try (var channel = java.nio.channels.SocketChannel.open(StandardProtocolFamily.UNIX)) {
                channel.connect(UnixDomainSocketAddress.of(sock));
                channel.write(ByteBuffer.wrap(bytes));
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 4; i++) {
                try (var channel = java.nio.channels.SocketChannel.open(StandardProtocolFamily.UNIX)) {
                    channel.connect(UnixDomainSocketAddress.of(sock));
                    channel.write(ByteBuffer.wrap(bytes));
                }
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline && small.getDroppedQueue() < 3) {
                Thread.sleep(10L);
            }
            assertEquals(3, small.getDroppedQueue());
            verify(mockRecorder, org.mockito.Mockito.atLeastOnce()).recordDroppedEvents("device-1", 1, "tls-forwarder");
            release.countDown();
            waitUntil(() -> small.getAcceptedEvents() >= 2);
        } finally {
            release.countDown();
            small.stop();
        }
        verify(mockRecorder, times(2)).recordExternalEvent(anyString(), any(), any(), any(), any(), any(), anyString(),
                anyString(), any());
    }

    @Test
    void captureStateFollowsRunLifecycleAndClearWithoutStateFileLeak() {
        assertTrue(server.start());
        assertFalse(Files.exists(statePath));
        DiagnosticRun first = activeRun("run-sink-0000000000000000000005", "device-1");
        recorder.onRunStarted(first);
        assertTrue(Files.exists(statePath));
        DiagnosticRun second = activeRun("run-sink-0000000000000000000006", "device-2");
        recorder.onRunStarted(second);
        try {
            JsonNode state = mapper.readTree(Files.readAllBytes(statePath));
            assertEquals(2, state.get("devices").size());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        recorder.clearAll();
        assertFalse(Files.exists(statePath));
        recorder.onRunStarted(first);
        assertTrue(Files.exists(statePath));
        recorder.onRunRemoved(first.getId());
        assertFalse(Files.exists(statePath));
    }

    @Test
    void existingSharedParentDirectoryIsNeverChmoddedButDedicatedCreatedDirectoryIs0700() throws Exception {
        Path shared = tempDir.resolve("shared");
        Files.createDirectory(shared);
        Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxr-xr-x"));
        Path sharedSock = shared.resolve("events.sock");
        Path sharedState = shared.resolve("active.json");
        DeviceEventSinkServer sharedServer = new DeviceEventSinkServer(recorder, deviceService, registry, mapper, clock,
                sharedSock.toString(), sharedState.toString(), 16);
        try {
            assertTrue(sharedServer.start());
            assertEquals("rwxr-xr-x", PosixFilePermissions.toString(Files.getPosixFilePermissions(shared)),
                    "existing shared parent directory must never be chmodded");
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(sharedSock)));
            DiagnosticRun run = activeRun("run-sink-0000000000000000000007", "device-1");
            recorder.onRunStarted(run);
            assertTrue(Files.exists(sharedState));
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(sharedState)));
            recorder.onRunFinished(run);
        } finally {
            sharedServer.stop();
        }
        assertTrue(Files.isDirectory(shared), "shared directory must survive shutdown");
        assertFalse(Files.exists(sharedSock));

        Path dedicated = tempDir.resolve("dedicated");
        Path dedicatedSock = dedicated.resolve("events.sock");
        Path dedicatedState = dedicated.resolve("active.json");
        DeviceEventSinkServer dedicatedServer = new DeviceEventSinkServer(recorder, deviceService, registry, mapper,
                clock, dedicatedSock.toString(), dedicatedState.toString(), 16);
        try {
            assertFalse(Files.exists(dedicated));
            assertTrue(dedicatedServer.start());
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dedicated)),
                    "a leaf directory created by the sink must be 0700");
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dedicatedSock)));
        } finally {
            dedicatedServer.stop();
        }
    }

    @Test
    void startupFailureIsCountedAndLeavesParentUntouched() throws Exception {
        Path blocker = tempDir.resolve("not-a-directory");
        Files.writeString(blocker, "file");
        Files.setPosixFilePermissions(blocker, PosixFilePermissions.fromString("rw-r--r--"));
        DeviceEventSinkServer failing = new DeviceEventSinkServer(recorder, deviceService, registry, mapper, clock,
                blocker.resolve("events.sock").toString(), blocker.resolve("active.json").toString(), 16);
        assertFalse(failing.start());
        assertFalse(failing.isRunning());
        assertEquals(1, failing.getStartupFailures(), "startup failure must be visible via counter/health");
        assertEquals("rw-r--r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(blocker)));
        assertFalse(Files.exists(blocker.resolve("events.sock")));
    }

    @Test
    void recordingEnabledDeviceWithoutRunFeedsFilterDecisionRecorderMetadataOnly() throws Exception {
        Device device = deviceService.getDeviceById("device-1");
        device.setDomainRecordingEnabled(true);
        when(deviceService.getDevices(false)).thenReturn(List.of(device));
        assertTrue(server.start());
        assertTrue(Files.exists(statePath), "recording-enabled device activates the local sink gate");
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(statePath)));
        JsonNode state = mapper.readTree(Files.readAllBytes(statePath));
        assertEquals(1, state.get("v").intValue());
        assertEquals(1, state.get("devices").size());
        assertEquals("device-1", state.get("devices").get(0).asText());
        String stateRaw = Files.readString(statePath);
        assertFalse(stateRaw.contains("203.0.113.5"));
        assertFalse(stateRaw.contains("domainRecordingEnabled"));
        assertFalse(stateRaw.contains("ipAddress"));

        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "music.example", "tcp", "ok", null));
        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "slow.example", "tcp", "timeout", null));
        send(eventJson("clientIp", "203.0.113.5", "QUIC", "video.example", "quic", "allowed", null));
        send(eventJson("clientIp", "203.0.113.5", "QUIC", "ads.example", "quic", "blocked", null));
        waitUntil(() -> decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.size() == 4);

        List<FilterDecisionEvent> events = decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events;
        assertEquals(4, events.size());
        for (FilterDecisionEvent event : events) {
            assertEquals("connection", event.getKind());
            assertTrue(event.isConnection());
            assertEquals("none", event.getRule().getType());
            assertNull(event.getRule().getRuleId());
            assertNull(event.getRuleScope());
            assertEquals("device-1", event.getDeviceId());
        }
        FilterDecisionEvent tlsOk = byTarget(events, "music.example");
        assertEquals("TLS", tlsOk.getLayer());
        assertEquals("sink-tls", tlsOk.getSource());
        assertEquals("allowed", tlsOk.getDecision());
        FilterDecisionEvent tlsTimeout = byTarget(events, "slow.example");
        assertEquals("TLS", tlsTimeout.getLayer());
        assertEquals("sink-tls", tlsTimeout.getSource());
        assertEquals("blocked", tlsTimeout.getDecision());
        FilterDecisionEvent quicAllowed = byTarget(events, "video.example");
        assertEquals("QUIC", quicAllowed.getLayer());
        assertEquals("sink-quic", quicAllowed.getSource());
        assertEquals("allowed", quicAllowed.getDecision());
        FilterDecisionEvent quicBlocked = byTarget(events, "ads.example");
        assertEquals("QUIC", quicBlocked.getLayer());
        assertEquals("sink-quic", quicBlocked.getSource());
        assertEquals("blocked", quicBlocked.getDecision());

        assertTrue(decisionRecorder.flush());
        try (Jedis jedis = pool.getResource()) {
            List<String> raw = jedis.lrange(FilterDecisionStore.listKey("device-1"), 0, -1);
            assertEquals(4, raw.size());
            for (String json : raw) {
                assertFalse(json.contains("203.0.113.5"), "client IP must never be persisted");
                assertFalse(json.contains("clientIp"));
                assertFalse(json.contains("\"port\""));
                assertFalse(json.contains("latencyMs"));
                assertFalse(json.contains("/SECRET"));
                assertFalse(json.contains("path"));
                assertFalse(json.contains("cookie"));
            }
        }
        assertEquals(0, server.getIgnoredMessages());
        assertEquals(4, server.getAcceptedEvents());
    }

    @Test
    void stateFilePublishesUnionOfActiveRunAndRecordingDevicesOnlyIds() throws Exception {
        Device device = deviceService.getDeviceById("device-1");
        device.setDomainRecordingEnabled(false);
        Device recordingOnly = new Device();
        recordingOnly.setId("device-2");
        recordingOnly.setIpAddresses(List.of(IpAddress.parse("203.0.113.6")));
        recordingOnly.setEnabled(true);
        recordingOnly.setDomainRecordingEnabled(true);
        when(deviceService.getDeviceById("device-2")).thenReturn(recordingOnly);
        when(deviceService.getDeviceByIp(IpAddress.parse("203.0.113.6"))).thenReturn(recordingOnly);
        when(deviceService.getDevices(false)).thenReturn(List.of(device, recordingOnly));

        assertTrue(server.start());
        assertTrue(Files.exists(statePath), "recording-enabled device keeps gate active without a run");
        JsonNode beforeRun = mapper.readTree(Files.readAllBytes(statePath));
        assertEquals("device-2", beforeRun.get("devices").get(0).asText());
        assertEquals(1, beforeRun.get("devices").size());

        DiagnosticRun run = activeRun("run-sink-0000000000000000000101", "device-1");
        recorder.onRunStarted(run);
        JsonNode withRun = mapper.readTree(Files.readAllBytes(statePath));
        assertEquals(2, withRun.get("devices").size());
        assertEquals("device-1", withRun.get("devices").get(0).asText());
        assertEquals("device-2", withRun.get("devices").get(1).asText());
        String raw = Files.readString(statePath);
        assertFalse(raw.contains("203.0.113.5"));
        assertFalse(raw.contains("203.0.113.6"));
        assertFalse(raw.contains("domainRecordingEnabled"));

        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "run-only.example", "tcp", "ok", null));
        send(eventJson("deviceId", "device-2", "TLS_HANDSHAKE", "record-only.example", "tcp", "ok", null));
        waitUntil(() -> recorder.listAllEvents(run).size() == 1
                && decisionRecorder.readDeviceEvents("device-2",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.size() == 1);
        Thread.sleep(100L);
        assertTrue(decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.isEmpty(),
                "run-only device must not feed persistent decisions when recording is off");
        assertEquals("run-only.example", recorder.listAllEvents(run).get(0).getDomain());
        List<FilterDecisionEvent> persistent = decisionRecorder.readDeviceEvents("device-2",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events;
        assertEquals(1, persistent.size());
        assertEquals("record-only.example", persistent.get(0).getTarget());

        // Coexistence: an active run for the recording-enabled device feeds both
        // recorders once per event (no duplicate run or decision rows).
        DiagnosticRun run2 = activeRun("run-sink-0000000000000000000102", "device-2");
        recorder.onRunStarted(run2);
        send(eventJson("deviceId", "device-2", "TLS_HANDSHAKE", "both.example", "tcp", "ok", null));
        waitUntil(() -> recorder.listAllEvents(run2).size() == 1
                && decisionRecorder.readDeviceEvents("device-2",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.size() == 2);
        assertEquals(1, recorder.listAllEvents(run2).size());
        assertEquals(2, decisionRecorder.readDeviceEvents("device-2",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.size());
        assertEquals(3, server.getReceivedMessages());

        recorder.onRunFinished(run);
        recorder.onRunFinished(run2);
        assertTrue(Files.exists(statePath), "recording-enabled device remains registered after run finish");
    }

    @Test
    void disabledUnknownAndRecordingOffDevicesAreDroppedWithoutLoggingPayloads() throws Exception {
        Device device = deviceService.getDeviceById("device-1");
        device.setDomainRecordingEnabled(true);
        device.setEnabled(false);
        when(deviceService.getDevices(false)).thenReturn(List.of(device));
        assertTrue(server.start());
        assertFalse(Files.exists(statePath), "disabled recording device must not activate gate");

        Device enabledDevice = new Device();
        enabledDevice.setId("device-3");
        enabledDevice.setIpAddresses(List.of(IpAddress.parse("203.0.113.7")));
        enabledDevice.setEnabled(true);
        enabledDevice.setDomainRecordingEnabled(false);
        when(deviceService.getDeviceById("device-3")).thenReturn(enabledDevice);
        when(deviceService.getDeviceByIp(IpAddress.parse("203.0.113.7"))).thenReturn(enabledDevice);

        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "disabled.example", "tcp", "ok", null));
        send(eventJson("clientIp", "203.0.113.5", "QUIC", "disabled-ip.example", "quic", "allowed", null));
        send(eventJson("deviceId", "device-3", "TLS_HANDSHAKE", "recording-off.example", "tcp", "ok", null));
        send(eventJson("clientIp", "203.0.113.7", "QUIC", "recording-off-ip.example", "quic", "allowed", null));
        waitUntil(() -> server.getIgnoredMessages() == 4);
        Thread.sleep(100L);
        assertEquals(0, server.getAcceptedEvents());
        assertTrue(decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.isEmpty());
        assertTrue(decisionRecorder.readDeviceEvents("device-3",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.isEmpty());
        assertFalse(Files.exists(statePath));
    }

    @Test
    void recordingDisabledRunOnlyCaptureStillWorksAndCleansStateFile() throws Exception {
        assertTrue(server.start());
        assertFalse(Files.exists(statePath));
        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "inert.example", "tcp", "ok", null));
        waitUntil(() -> server.getIgnoredMessages() == 1);
        assertTrue(decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.isEmpty());

        DiagnosticRun run = activeRun("run-sink-0000000000000000000103", "device-1");
        recorder.onRunStarted(run);
        assertTrue(Files.exists(statePath));
        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "run-only.example", "tcp", "ok", null));
        waitUntil(() -> recorder.listAllEvents(run).size() == 1);
        assertTrue(decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.isEmpty());
        recorder.onRunFinished(run);
        assertFalse(Files.exists(statePath), "run-scoped state file cleanup stays intact");
    }

    @Test
    void recordingToggleRefreshesStateFileImmediately() throws Exception {
        Device device = deviceService.getDeviceById("device-1");
        device.setDomainRecordingEnabled(false);
        when(deviceService.getDevices(false)).thenReturn(List.of(device));
        assertTrue(server.start());
        ArgumentCaptor<DeviceService.DeviceChangeListener> captor =
                ArgumentCaptor.forClass(DeviceService.DeviceChangeListener.class);
        verify(deviceService).addListener(captor.capture());
        assertFalse(Files.exists(statePath));
        device.setDomainRecordingEnabled(true);
        captor.getValue().onChange(device);
        assertTrue(Files.exists(statePath));
        assertEquals("device-1", mapper.readTree(Files.readAllBytes(statePath)).get("devices").get(0).asText());
        device.setDomainRecordingEnabled(false);
        captor.getValue().onChange(device);
        assertFalse(Files.exists(statePath));
    }

    @Test
    void queuedBatchIsRevalidatedAtIngestWhenRecordingIsToggledOff() throws Exception {
        Device device = deviceService.getDeviceById("device-1");
        device.setEnabled(true);
        device.setDomainRecordingEnabled(true);
        when(deviceService.getDevices(false)).thenReturn(List.of(device));
        AtomicReference<Device> current = new AtomicReference<>(device);
        AtomicInteger lookups = new AtomicInteger();
        CountDownLatch ingestLookup = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(deviceService.getDeviceById("device-1")).thenAnswer(inv -> {
            int call = lookups.incrementAndGet();
            if (call == 2) {
                ingestLookup.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
            }
            return current.get();
        });
        assertTrue(server.start());
        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "queued.example", "tcp", "ok", null));
        assertTrue(ingestLookup.await(5, TimeUnit.SECONDS), "worker reached ingest lookup");
        device.setDomainRecordingEnabled(false);
        release.countDown();
        Thread.sleep(200L);
        assertTrue(decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.isEmpty());
        try (Jedis jedis = pool.getResource()) {
            assertFalse(jedis.exists(FilterDecisionStore.listKey("device-1")));
            assertFalse(jedis.exists(FilterDecisionStore.metaKey("device-1")));
        }
        assertEquals(0, server.getAcceptedEvents());
    }

    @Test
    void queuedBatchAfterDeviceDeleteAndPurgeCannotRecreateDecisionKeys() throws Exception {
        Device device = deviceService.getDeviceById("device-1");
        device.setEnabled(true);
        device.setDomainRecordingEnabled(true);
        when(deviceService.getDevices(false)).thenReturn(List.of(device));
        AtomicReference<Device> current = new AtomicReference<>(device);
        AtomicInteger lookups = new AtomicInteger();
        AtomicLong blockAtLookup = new AtomicLong(-1);
        CountDownLatch ingestLookup = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(deviceService.getDeviceById("device-1")).thenAnswer(inv -> {
            long call = lookups.incrementAndGet();
            if (call == blockAtLookup.get()) {
                ingestLookup.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
            }
            return current.get();
        });
        assertTrue(server.start());
        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "before-delete.example", "tcp", "ok", null));
        waitUntil(() -> decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.size() == 1);
        assertTrue(decisionRecorder.flush());
        try (Jedis jedis = pool.getResource()) {
            assertEquals(1L, jedis.llen(FilterDecisionStore.listKey("device-1")));
        }

        blockAtLookup.set(lookups.get() + 2L); // next handle lookup + next ingest lookup
        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "after-delete.example", "tcp", "ok", null));
        assertTrue(ingestLookup.await(5, TimeUnit.SECONDS), "worker reached ingest lookup for queued event");
        current.set(null);
        decisionRecorder.purgeDevice("device-1");
        release.countDown();
        Thread.sleep(200L);
        try (Jedis jedis = pool.getResource()) {
            assertFalse(jedis.exists(FilterDecisionStore.listKey("device-1")));
            assertFalse(jedis.exists(FilterDecisionStore.metaKey("device-1")));
            assertFalse(jedis.sismember(FilterDecisionStore.INDEX_KEY, "device-1"));
        }
        assertTrue(decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.isEmpty());
        assertEquals(1, server.getAcceptedEvents());
    }

    @Test
    void senderReportedDropsForDecisionOnlyDeviceAreReflectedInRecorderCoverage() throws Exception {
        Device device = deviceService.getDeviceById("device-1");
        device.setEnabled(true);
        device.setDomainRecordingEnabled(true);
        when(deviceService.getDevices(false)).thenReturn(List.of(device));
        assertTrue(server.start());
        send(eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "dropped.example", "tcp", "ok", "\"dropped\":2"));
        waitUntil(() -> decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100).events.size() == 1
                && decisionRecorder.getDeviceCoverage("device-1").dropped >= 2);
        assertTrue(decisionRecorder.flush());
        FilterDecisionRecorder.DeviceReadResult result = decisionRecorder.readDeviceEvents("device-1",
                clock.instant().minusSeconds(3600), clock.instant().plusSeconds(1), 100);
        assertEquals(1, result.events.size());
        assertEquals(2L, result.dropped);
        assertEquals(2L, decisionRecorder.getDeviceCoverage("device-1").dropped);
        try (Jedis jedis = pool.getResource()) {
            assertEquals(1L, jedis.llen(FilterDecisionStore.listKey("device-1")));
            assertTrue(jedis.get(FilterDecisionStore.metaKey("device-1")).contains("\"dropped\":2"));
        }
    }

    @Test
    void decisionOnlySinkQueueOverflowIsAccountedInFilterDecisionRecorder() throws Exception {
        Device device = deviceService.getDeviceById("device-1");
        device.setEnabled(true);
        device.setDomainRecordingEnabled(true);
        when(deviceService.getDevices(false)).thenReturn(List.of(device));
        FilterDecisionRecorder mockDecisionRecorder = mock(FilterDecisionRecorder.class);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(inv -> {
            entered.countDown();
            release.await(5, TimeUnit.SECONDS);
            return null;
        }).when(mockDecisionRecorder).recordDecision(anyString(), anyString(), anyString(), anyString(),
                any(), any(), anyString(), anyString());
        DeviceEventInstrumentationRegistry mockRegistry = new DeviceEventInstrumentationRegistry(clock);
        Path sock = tempDir.resolve("decision-overflow.sock");
        Path st = tempDir.resolve("decision-overflow.json");
        DeviceEventSinkServer small = new DeviceEventSinkServer(recorder, deviceService, mockRegistry, mapper,
                clock, sock.toString(), st.toString(), 1);
        small.setFilterDecisionRecorder(mockDecisionRecorder);
        try {
            assertTrue(small.start());
            String msg = eventJson("deviceId", "device-1", "TLS_HANDSHAKE", "example.com", "tcp", "ok", null);
            send(sock, msg);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 4; i++) {
                send(sock, msg);
            }
            waitUntil(() -> small.getDroppedQueue() == 3);
            verify(mockDecisionRecorder, times(3)).recordDroppedEvents("device-1", 1);
            release.countDown();
            waitUntil(() -> small.getAcceptedEvents() >= 2);
        } finally {
            release.countDown();
            small.stop();
        }
    }

    @Test
    void connectionDecisionNormalizationCoversAllSinkOutcomes() {
        assertEquals("allowed", DeviceEventSinkServer.normalizeConnectionDecision("ok"));
        assertEquals("allowed", DeviceEventSinkServer.normalizeConnectionDecision("ALLOWED"));
        assertEquals("blocked", DeviceEventSinkServer.normalizeConnectionDecision("blocked"));
        assertEquals("blocked", DeviceEventSinkServer.normalizeConnectionDecision("failed"));
        assertEquals("blocked", DeviceEventSinkServer.normalizeConnectionDecision("timeout"));
        assertEquals("blocked", DeviceEventSinkServer.normalizeConnectionDecision("error"));
        assertEquals("blocked", DeviceEventSinkServer.normalizeConnectionDecision("unsupported"));
        assertNull(DeviceEventSinkServer.normalizeConnectionDecision("fallback"));
        assertNull(DeviceEventSinkServer.normalizeConnectionDecision(null));
    }

    private static FilterDecisionEvent byTarget(List<FilterDecisionEvent> events, String target) {
        return events.stream().filter(e -> target.equals(e.getTarget())).findFirst().orElseThrow();
    }

    private static DeviceEventAvailability availabilityOf(DeviceEventQueryResult result, DeviceEventStage stage) {
        return result.getAvailability().stream()
                .filter(a -> a.getStage() == stage)
                .findFirst()
                .map(DeviceEventStageAvailability::getAvailability)
                .orElse(null);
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
