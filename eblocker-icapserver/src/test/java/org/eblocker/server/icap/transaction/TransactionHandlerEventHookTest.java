package org.eblocker.server.icap.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.channel.embedded.EmbeddedChannel;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunProgress;
import org.eblocker.server.common.diagnostics.DiagnosticRunState;
import org.eblocker.server.common.diagnostics.DiagnosticRunStore;
import org.eblocker.server.common.recorder.DeviceEventQueryResult;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventStage;
import org.eblocker.server.common.recorder.DeviceEventStageAvailability;
import org.eblocker.server.common.recorder.DeviceEventAvailability;
import org.eblocker.server.common.recorder.TransactionRecorder;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionHandlerEventHookTest {

    private DeviceEventRecorder recorder;
    private TransactionProcessorsConfiguration configuration;
    private TransactionRecorder transactionRecorder;
    private Session session;

    @BeforeEach
    void setUp() {
        recorder = mock(DeviceEventRecorder.class);
        when(recorder.isCapturingDevice("device-1")).thenReturn(true);
        configuration = mock(TransactionProcessorsConfiguration.class);
        transactionRecorder = mock(TransactionRecorder.class);
        session = mock(Session.class);
        when(session.getDeviceId()).thenReturn("device-1");
    }

    @Test
    void allowedHttpsRequestEmitsConnectMetadataWithoutTlsOrPath() {
        when(configuration.getRequestProcessors()).thenReturn(List.of());
        TransactionHandler handler = new TransactionHandler(configuration, transactionRecorder, recorder,
                FatalErrorHandler.noOp());
        Transaction transaction = mock(Transaction.class);
        when(transaction.isRequest()).thenReturn(true);
        when(transaction.getSession()).thenReturn(session);
        when(transaction.getUrl()).thenReturn("https://example.com:8443/SECRET_PATH?token=SECRET_QUERY");
        when(transaction.isResponse()).thenReturn(false);

        EmbeddedChannel channel = new EmbeddedChannel(handler);
        channel.writeInbound(transaction);
        channel.finishAndReleaseAll();

        verify(recorder).recordConnectTcp("device-1", "example.com", 8443, "tcp", "icap");
        verify(recorder, never()).recordAbort(anyString(), anyString(), anyString(), anyString());
        verify(transactionRecorder).addTransaction(any(Transaction.class), org.mockito.ArgumentMatchers.eq(true));
    }

    @Test
    void allowedForwardedHttpsResponseIsConnectNotAbortAndTlsStaysNotInstrumented() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        Instant now = Instant.now();
        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "transaction-hook-real-recorder");
            t.setDaemon(true);
            return t;
        });
        DeviceEventRecorder realRecorder = new DeviceEventRecorder(mock(DiagnosticRunStore.class), mapper,
                Clock.fixed(now, ZoneOffset.UTC), executor, 100, 2097152L, 50, 120L);
        try {
            DiagnosticRun run = new DiagnosticRun();
            run.setId("run-000000000000000000000031");
            run.setTool("DEVICE_ANALYSIS");
            run.setDeviceId("device-1");
            run.setState(DiagnosticRunState.RUNNING);
            run.setStartedAt(now);
            run.setEndsAt(now.plusSeconds(600));
            run.setExpiresAt(now.plusSeconds(3660));
            run.setProgress(new DiagnosticRunProgress());
            realRecorder.onRunStarted(run);

            AtomicBoolean response = new AtomicBoolean(false);
            AtomicBoolean complete = new AtomicBoolean(false);
            TransactionProcessor forwarderLike = t -> {
                response.set(true);
                complete.set(false);
                return false;
            };
            TransactionProcessor responseFinalizer = t -> {
                complete.set(true);
                return false;
            };
            when(configuration.getRequestProcessors()).thenReturn(List.of(forwarderLike));
            when(configuration.getResponseProcessors()).thenReturn(List.of(responseFinalizer));
            TransactionHandler handler = new TransactionHandler(configuration, transactionRecorder, realRecorder,
                    FatalErrorHandler.noOp());
            Transaction transaction = mock(Transaction.class);
            when(transaction.isRequest()).thenReturn(true);
            when(transaction.getSession()).thenReturn(session);
            when(transaction.getUrl()).thenReturn(
                    "https://user:SECRET_PASS@music.amazon.de:8443/SECRET_PATH?token=SECRET_QUERY#SECRET_FRAG");
            when(transaction.isResponse()).thenAnswer(inv -> response.get());
            when(transaction.isComplete()).thenAnswer(inv -> complete.get());
            when(transaction.getDecision()).thenReturn(Decision.NO_DECISION);
            when(transaction.getFilterResult()).thenReturn(null);

            EmbeddedChannel channel = new EmbeddedChannel(handler);
            channel.writeInbound(transaction);
            channel.finishAndReleaseAll();

            DeviceEventQueryResult result = realRecorder.queryEvents(run, 0, null, null, 100);
            assertEquals(1, result.getEvents().size());
            assertEquals(DeviceEventStage.CONNECT_TCP, result.getEvents().get(0).getStage());
            assertEquals("music.amazon.de", result.getEvents().get(0).getDomain());
            assertEquals(8443, result.getEvents().get(0).getPort());
            assertTrue(result.getEvents().stream().noneMatch(e -> e.getStage() == DeviceEventStage.ABORT));
            assertTrue(result.getEvents().stream().noneMatch(e -> e.getStage() == DeviceEventStage.TLS_HANDSHAKE));
            DeviceEventStageAvailability tlsAvailability = result.getAvailability().stream()
                    .filter(a -> a.getStage() == DeviceEventStage.TLS_HANDSHAKE)
                    .findFirst().orElseThrow();
            assertEquals(DeviceEventAvailability.NOT_INSTRUMENTED, tlsAvailability.getAvailability());
            String json = mapper.writeValueAsString(result.getEvents());
            assertFalse(json.contains("SECRET"), json);
            verify(transactionRecorder).addTransaction(any(Transaction.class), org.mockito.ArgumentMatchers.eq(false));
        } finally {
            realRecorder.shutdown();
            executor.shutdownNow();
        }
    }

    @Test
    void explicitBlockDecisionWithoutFilterResultEmitsAbort() {
        when(configuration.getRequestProcessors()).thenReturn(List.of());
        TransactionHandler handler = new TransactionHandler(configuration, transactionRecorder, recorder,
                FatalErrorHandler.noOp());
        Transaction transaction = mock(Transaction.class);
        when(transaction.isRequest()).thenReturn(true);
        when(transaction.getSession()).thenReturn(session);
        when(transaction.getUrl()).thenReturn("https://blocked.example/path?q=SECRET");
        when(transaction.isResponse()).thenReturn(false);
        when(transaction.getDecision()).thenReturn(Decision.BLOCK);

        EmbeddedChannel channel = new EmbeddedChannel(handler);
        channel.writeInbound(transaction);
        channel.finishAndReleaseAll();

        verify(recorder).recordAbort("device-1", "blocked.example", "block", "icap");
        verify(recorder, never()).recordConnectTcp(anyString(), anyString(), any(), anyString(), anyString());
    }

    @Test
    void blockedTransactionEmitsAbort() {
        AtomicBoolean blocked = new AtomicBoolean(true);
        TransactionProcessor blockingProcessor = t -> {
            t.block();
            return false;
        };
        when(configuration.getRequestProcessors()).thenReturn(List.of(blockingProcessor));
        TransactionHandler handler = new TransactionHandler(configuration, transactionRecorder, recorder,
                FatalErrorHandler.noOp());
        Transaction transaction = mock(Transaction.class);
        when(transaction.isRequest()).thenReturn(true);
        when(transaction.getSession()).thenReturn(session);
        when(transaction.getUrl()).thenReturn("https://blocked.example/path?q=SECRET");
        doAnswer(inv -> blocked.get()).when(transaction).isComplete();
        when(transaction.isResponse()).thenAnswer(inv -> blocked.get());
        when(transaction.getFilterResult()).thenReturn(FilterResult.block(mock(Filter.class)));

        EmbeddedChannel channel = new EmbeddedChannel(handler);
        channel.writeInbound(transaction);
        channel.finishAndReleaseAll();

        verify(recorder).recordAbort("device-1", "blocked.example", "block", "icap");
        verify(recorder, never()).recordConnectTcp(anyString(), anyString(), any(), anyString(), anyString());
    }

    @Test
    void processorExceptionEmitsAbortAndStillFailsOpen() {
        TransactionProcessor failing = t -> {
            throw new RuntimeException("SECRET_FAILURE");
        };
        when(configuration.getRequestProcessors()).thenReturn(List.of(failing));
        TransactionHandler handler = new TransactionHandler(configuration, transactionRecorder, recorder,
                FatalErrorHandler.noOp());
        Transaction transaction = mock(Transaction.class);
        when(transaction.isRequest()).thenReturn(true);
        when(transaction.getSession()).thenReturn(session);
        when(transaction.getUrl()).thenReturn("https://example.com/SECRET_PATH?token=SECRET_QUERY");
        when(transaction.isResponse()).thenReturn(false);

        EmbeddedChannel channel = new EmbeddedChannel(handler);
        assertDoesNotThrow(() -> channel.writeInbound(transaction));
        channel.finishAndReleaseAll();

        verify(recorder).recordAbort("device-1", "example.com", "exception", "icap");
    }

    @Test
    void recorderFailureDoesNotBreakTransactionHandling() {
        doThrow(new RuntimeException("SECRET_RECORDER_FAILURE")).when(recorder)
                .recordConnectTcp(anyString(), anyString(), any(), anyString(), anyString());
        when(configuration.getRequestProcessors()).thenReturn(List.of());
        TransactionHandler handler = new TransactionHandler(configuration, transactionRecorder, recorder,
                FatalErrorHandler.noOp());
        Transaction transaction = mock(Transaction.class);
        when(transaction.isRequest()).thenReturn(true);
        when(transaction.getSession()).thenReturn(session);
        when(transaction.getUrl()).thenReturn("https://example.com/");
        when(transaction.isResponse()).thenReturn(false);

        EmbeddedChannel channel = new EmbeddedChannel(handler);
        assertDoesNotThrow(() -> channel.writeInbound(transaction));
        channel.finishAndReleaseAll();
        verify(transactionRecorder).addTransaction(any(Transaction.class), org.mockito.ArgumentMatchers.eq(true));
    }
}
