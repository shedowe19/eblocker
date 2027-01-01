package org.eblocker.server.common.recorder;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.TestDeviceFactory;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.http.web.exception.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

public class TransactionRecorderTest {

    private DataSource dataSource;
    private BaseURLs baseURLs;
    private ScheduledExecutorService executor;
    private Device deviceA;
    private Device deviceB;
    private TransactionRecorder recorder;

    @BeforeEach
    public void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        baseURLs = Mockito.mock(BaseURLs.class);
        executor = Mockito.mock(ScheduledExecutorService.class);
        ScheduledFuture<?> future = Mockito.mock(ScheduledFuture.class);
        when(executor.schedule(any(Runnable.class), anyLong(), any(TimeUnit.class))).thenReturn((ScheduledFuture) future);

        deviceA = TestDeviceFactory.createDevice("aaaaaaaaaa01", "192.168.1.10", true);
        deviceB = TestDeviceFactory.createDevice("bbbbbbbbbb02", "192.168.1.11", true);
        when(dataSource.getDevice(deviceA.getId())).thenReturn(deviceA);
        when(dataSource.getDevice(deviceB.getId())).thenReturn(deviceB);
        when(baseURLs.selectURLForPage(any())).thenReturn("http://192.168.1.2:80");

        recorder = new TransactionRecorder(executor, dataSource, baseURLs,
                100, 300, 1024 * 1024, 7200);
    }

    @Test
    public void secondActivationIsRejectedWithoutChangingRunningRecording() {
        recorder.activate(new TransactionRecorderInfo(deviceA.getId(), 300L, 1024L, false, 0L, 0L, 0));
        assertTrue(recorder.getInfo().isActive());

        assertThrows(ConflictException.class, () ->
                recorder.activate(new TransactionRecorderInfo(deviceB.getId(), 60L, 2048L, false, 0L, 0L, 0)));

        TransactionRecorderInfo info = recorder.getInfo();
        assertTrue(info.isActive());
        assertEquals(deviceA.getId(), info.getDeviceId());
        assertEquals(300L, info.getTimeLimitSeconds());
        assertEquals(1024L, info.getSizeLimitBytes());
    }

    @Test
    public void transactionSizeIsCountedAndSizeLimitStopsRecording() {
        recorder.activate(new TransactionRecorderInfo(deviceA.getId(), 300L, 100L, false, 0L, 0L, 0));
        recorder.addTransaction(transaction(deviceA, "192.168.1.10", new byte[60]), true);
        TransactionRecorderInfo info = recorder.getInfo();
        assertTrue(info.isActive());
        assertEquals(60L, info.getGatheredBytes());

        recorder.addTransaction(transaction(deviceA, "192.168.1.10", new byte[50]), true);
        info = recorder.getInfo();
        assertFalse(info.isActive());
        assertEquals(110L, info.getGatheredBytes());
        assertEquals("size limit reached", info.getStopReason());
    }

    @Test
    public void transactionWithoutBodyStillCountsRecordedData() {
        recorder.activate(new TransactionRecorderInfo(deviceA.getId(), 300L, 1024L, false, 0L, 0L, 0));
        Transaction transaction = Mockito.mock(Transaction.class);
        FullHttpRequest request = Mockito.mock(FullHttpRequest.class);
        HttpHeaders headers = Mockito.mock(HttpHeaders.class);
        when(request.getMethod()).thenReturn(HttpMethod.GET);
        when(request.headers()).thenReturn(headers);
        when(headers.names()).thenReturn(Collections.singleton("Host"));
        when(headers.getAll("Host")).thenReturn(Collections.singletonList("example.com"));
        when(transaction.getOriginalClientIP()).thenReturn(IpAddress.parse("192.168.1.10"));
        when(transaction.getUrl()).thenReturn("https://example.com/page");
        when(transaction.getDomain()).thenReturn("example.com");
        when(transaction.getRequest()).thenReturn(request);
        when(transaction.getContent()).thenReturn(new StringBuilder("payload"));

        recorder.addTransaction(transaction, true);

        assertEquals(7L, recorder.getInfo().getGatheredBytes());
        assertNull(recorder.getInfo().getStopReason());
    }

    private Transaction transaction(Device device, String clientIp, byte[] body) {
        Transaction transaction = Mockito.mock(Transaction.class);
        FullHttpRequest request = Mockito.mock(FullHttpRequest.class);
        FullHttpResponse response = Mockito.mock(FullHttpResponse.class);
        HttpHeaders headers = Mockito.mock(HttpHeaders.class);
        when(request.getMethod()).thenReturn(HttpMethod.GET);
        when(request.headers()).thenReturn(headers);
        when(headers.names()).thenReturn(Collections.emptySet());
        ByteBuf content = Unpooled.wrappedBuffer(body);
        when(response.content()).thenReturn(content);
        when(transaction.getOriginalClientIP()).thenReturn(IpAddress.parse(clientIp));
        when(transaction.getUrl()).thenReturn("https://example.com/" + body.length);
        when(transaction.getDomain()).thenReturn("example.com");
        when(transaction.getRequest()).thenReturn(request);
        when(transaction.getResponse()).thenReturn(response);
        return transaction;
    }

    @Test
    public void missingRecordPreventsReplacement(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root) {
        TransactionRecorder next = new TransactionRecorder(executor, dataSource, baseURLs,
                100, 300, 1024, 7200, new TransactionHistory(root.resolve("transactions")));
        when(dataSource.getIds(RecordedTransaction.class)).thenReturn(new java.util.TreeSet<>(java.util.Set.of("RecordedTransaction:1")));
        assertThrows(ConflictException.class, () -> next.activate(
                new TransactionRecorderInfo(deviceA.getId(), 300L, 100L, false, 0L, 0L, 0)));
        assertFalse(next.getInfo().isActive());
        Mockito.verify(dataSource, Mockito.never()).deleteAll(RecordedTransaction.class);
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    public void previousResultsArchivedBeforeReplacement(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root)
            throws java.io.IOException {
        var dir = root.resolve("transactions");
        TransactionRecorder next = new TransactionRecorder(executor, dataSource, baseURLs,
                100, 300, 1024, 7200, new TransactionHistory(dir));
        when(dataSource.getIds(RecordedTransaction.class)).thenReturn(new java.util.TreeSet<>(java.util.Set.of("RecordedTransaction:1")));
        when(dataSource.get(RecordedTransaction.class, 1)).thenReturn(new RecordedTransaction(
                1, new java.util.Date(456), "secret-session", "GET", "https://example.test/secret?key=secret",
                "example.test", "secret-referrer", "ALLOWED", "secret-rule",
                java.util.Map.of("Cookie", java.util.List.of("secret-cookie"))));
        Mockito.doAnswer(call -> {
            try (var files = java.nio.file.Files.list(dir)) {
                var entries = files.toList();
                assertEquals(1, entries.size());
                var path = entries.get(0);
                assertTrue(path.toString().endsWith(".json"));
                var json = java.nio.file.Files.readString(path);
                assertTrue(json.contains("example.test"));
                assertTrue(json.contains("ALLOWED"));
                assertTrue(json.contains("456"));
                assertFalse(json.contains("secret"));
                assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(
                        java.nio.file.Files.getPosixFilePermissions(path)));
            }
            return null;
        }).when(dataSource).deleteAll(RecordedTransaction.class);
        next.activate(new TransactionRecorderInfo(deviceA.getId(), 300L, 100L, false, 0L, 0L, 0));
        Mockito.verify(dataSource).deleteAll(RecordedTransaction.class);
        assertTrue(next.getInfo().isActive());
    }

}
