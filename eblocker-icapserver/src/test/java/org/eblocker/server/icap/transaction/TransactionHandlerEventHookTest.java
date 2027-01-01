package org.eblocker.server.icap.transaction;

import io.netty.channel.embedded.EmbeddedChannel;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.TransactionRecorder;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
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
    void allowedHttpsRequestEmitsConnectAndTlsMetadataWithoutPathOrQuery() {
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
        verify(recorder).recordTlsHandshake("device-1", "example.com", 8443, "ok", null, "icap");
        verify(recorder, never()).recordAbort(anyString(), anyString(), anyString(), anyString());
        verify(transactionRecorder).addTransaction(any(Transaction.class), org.mockito.ArgumentMatchers.eq(true));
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
