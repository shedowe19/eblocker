package org.eblocker.server.http.service;

import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.developer.DeveloperConsoleTicket;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.WebServer;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

public class DeveloperConsoleServiceTest {

    private static final Pattern TICKET_PATTERN = Pattern.compile("[0-9a-f]{64}");
    private static final long TTL_MILLIS = 30_000L;

    private DeveloperModeService modeService;
    private AtomicLong clock;
    private DeveloperConsoleService service;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        modeService = Mockito.mock(DeveloperModeService.class);
        when(modeService.isActive()).thenReturn(true);
        clock = new AtomicLong(1_000_000L);
        service = new DeveloperConsoleService(modeService, List.of("/bin/cat"), clock::get, TTL_MILLIS);
    }

    @AfterEach
    void tearDown() {
        if (service != null) {
            service.terminateAllSessions();
        }
    }

    @Test
    void ticketHas32RandomBytesHexAnd30SecondTtl() throws Exception {
        DeveloperConsoleTicket ticket = service.issueTicket(AppContext.ADMINCONSOLE);

        assertTrue(TICKET_PATTERN.matcher(ticket.getTicket()).matches(), ticket.getTicket());
        assertEquals(64, ticket.getTicket().length());
        assertEquals(30, ticket.getExpiresInSeconds());
        assertEquals(Duration.ofMinutes(15), DeveloperConsoleService.SESSION_IDLE_TIMEOUT);

        String json = new String(JsonHttpSerializer.getDefault().serialize(ticket), StandardCharsets.UTF_8);
        assertTrue(json.contains("\"ticket\":\"" + ticket.getTicket() + "\""), json);
        assertTrue(json.contains("\"expiresInSeconds\":30"), json);
    }

    @Test
    void issuedTicketsAreUnique() {
        DeveloperConsoleTicket first = service.issueTicket(AppContext.ADMINCONSOLE);
        DeveloperConsoleTicket second = service.issueTicket(AppContext.ADMINCONSOLE);
        assertNotEquals(first.getTicket(), second.getTicket());
    }

    @Test
    void ticketIsSingleUse() {
        DeveloperConsoleTicket ticket = service.issueTicket(AppContext.ADMINCONSOLE);

        assertTrue(service.consumeTicket(ticket.getTicket()));
        assertFalse(service.consumeTicket(ticket.getTicket()));
        assertEquals(0, service.pendingTicketCount());
    }

    @Test
    void ticketJustBeforeTtlIsAccepted() {
        DeveloperConsoleTicket ticket = service.issueTicket(AppContext.ADMINCONSOLE);
        clock.addAndGet(TTL_MILLIS - 1);

        assertTrue(service.consumeTicket(ticket.getTicket()));
    }

    @Test
    void expiredTicketIsRejected() {
        DeveloperConsoleTicket ticket = service.issueTicket(AppContext.ADMINCONSOLE);
        clock.addAndGet(TTL_MILLIS);

        assertFalse(service.consumeTicket(ticket.getTicket()));
    }

    @Test
    void expiredTicketsAreCleanedUpOnIssue() {
        DeveloperConsoleTicket expired = service.issueTicket(AppContext.ADMINCONSOLE);
        clock.addAndGet(TTL_MILLIS);
        DeveloperConsoleTicket fresh = service.issueTicket(AppContext.ADMINCONSOLE);

        assertEquals(1, service.pendingTicketCount());
        assertFalse(service.consumeTicket(expired.getTicket()));
        assertTrue(service.consumeTicket(fresh.getTicket()));
    }

    @Test
    void ticketIsBoundToAdminConsoleAppContext() {
        assertThrows(ForbiddenException.class, () -> service.issueTicket(null));
        assertThrows(ForbiddenException.class, () -> service.issueTicket(AppContext.CONSOLE));
        assertThrows(ForbiddenException.class, () -> service.issueTicket(AppContext.DASHBOARD));
        assertThrows(ForbiddenException.class, () -> service.issueTicket(AppContext.ADMINDASHBOARD));
        assertThrows(ForbiddenException.class, () -> service.issueTicket(AppContext.PUBLIC));
        assertEquals(0, service.pendingTicketCount());
    }

    @Test
    void inactiveDeveloperModeRejectsTicketIssuance() {
        when(modeService.isActive()).thenReturn(false);

        ForbiddenException exception = assertThrows(ForbiddenException.class,
                () -> service.issueTicket(AppContext.ADMINCONSOLE));

        assertEquals("adminconsole.developer.error.inactive", exception.getMessage());
        assertEquals(0, service.pendingTicketCount());
    }

    @Test
    void inactiveDeveloperModeRejectsTicketConsumption() {
        DeveloperConsoleTicket ticket = service.issueTicket(AppContext.ADMINCONSOLE);
        when(modeService.isActive()).thenReturn(false);

        assertFalse(service.consumeTicket(ticket.getTicket()));
    }

    @Test
    void invalidTicketsAreRejected() {
        assertFalse(service.consumeTicket(null));
        assertFalse(service.consumeTicket(""));
        assertFalse(service.consumeTicket("not-a-ticket"));
        assertFalse(service.consumeTicket("0".repeat(64)));
    }

    @Test
    void inactiveDeveloperModeRejectsConsoleSession() {
        when(modeService.isActive()).thenReturn(false);
        RecordingClient client = new RecordingClient();

        assertThrows(ForbiddenException.class, () -> service.openSession(client));

        assertFalse(client.closed());
        assertEquals(0, service.activeSessionCount());
    }

    @Test
    void relaysBytesToProcessAndEchoesOutput() throws Exception {
        RecordingClient client = new RecordingClient();
        DeveloperConsoleService.ConsoleSession session = service.openSession(client);
        try {
            assertEquals(1, service.activeSessionCount());
            assertTrue(session.isProcessAlive());

            byte[] first = "hello console\n".getBytes(StandardCharsets.UTF_8);
            session.write(first);
            assertArrayEquals(first, client.awaitBytes(first.length, 5));

            byte[] second = "second line\n".getBytes(StandardCharsets.UTF_8);
            session.write(second);
            assertArrayEquals(second, client.awaitBytes(second.length, 5));
        } finally {
            session.close();
        }

        assertTrue(client.awaitClosed(5));
        assertFalse(session.isProcessAlive());
        assertEquals(0, service.activeSessionCount());

        session.close();
        assertEquals(1, client.closeCount());
        assertEquals(0, service.activeSessionCount());
    }

    @Test
    void injectedConstructorRunsPackagedDeveloperConsoleScript() throws Exception {
        Path wrapper = tempDir.resolve("script_wrapper");
        Files.writeString(wrapper, "#!/bin/sh\necho \"$@\"\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwx------"));
        DeveloperConsoleService injected = new DeveloperConsoleService(modeService, wrapper.toString());
        RecordingClient client = new RecordingClient();
        try {
            injected.openSession(client);

            assertTrue(client.awaitClosed(5));
            assertEquals("developer_console\n", client.awaitAllText(5));
        } finally {
            injected.terminateAllSessions();
        }
    }

    @Test
    void injectedConstructorStopsSessionViaRootHelperOnClose() throws Exception {
        Path log = tempDir.resolve("wrapper.log");
        Path wrapper = tempDir.resolve("script_wrapper");
        Files.writeString(wrapper, "#!/bin/sh\n"
                + "echo \"$@\" >> " + log + "\n"
                + "case \"$1\" in\n"
                + "  developer_console) exec /bin/sleep 30 ;;\n"
                + "  developer_console_stop) kill -KILL \"$2\" 2>/dev/null || true; exit 0 ;;\n"
                + "esac\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwx------"));
        DeveloperConsoleService injected = new DeveloperConsoleService(modeService, wrapper.toString());
        RecordingClient client = new RecordingClient();
        try {
            DeveloperConsoleService.ConsoleSession session = injected.openSession(client);
            assertTrue(session.isProcessAlive());

            session.close();

            assertFalse(session.isProcessAlive());
            String calls = Files.readString(log, StandardCharsets.UTF_8);
            assertTrue(calls.contains("developer_console_stop "), calls);
        } finally {
            injected.terminateAllSessions();
        }
    }

    @Test
    void processExitClosesClientAndCleansSession() throws Exception {
        service.terminateAllSessions();
        DeveloperConsoleService exitService = new DeveloperConsoleService(modeService,
                List.of("/bin/echo", "bye"), clock::get, TTL_MILLIS);
        RecordingClient client = new RecordingClient();
        try {
            exitService.openSession(client);

            assertTrue(client.awaitClosed(5));
            assertEquals("bye\n", client.awaitAllText(5));
            assertTrue(waitUntil(() -> exitService.activeSessionCount() == 0, 5));
        } finally {
            exitService.terminateAllSessions();
        }
    }

    @Test
    void processStartFailureDoesNotLeakSession() {
        DeveloperConsoleService broken = new DeveloperConsoleService(modeService,
                List.of("/nonexistent/eblocker-developer-console"), clock::get, TTL_MILLIS);
        RecordingClient client = new RecordingClient();

        assertThrows(IllegalStateException.class, () -> broken.openSession(client));
        assertEquals(0, broken.activeSessionCount());
    }

    @Test
    void terminateAllSessionsDestroysProcessesAndClosesClients() throws Exception {
        RecordingClient client = new RecordingClient();
        DeveloperConsoleService.ConsoleSession session = service.openSession(client);
        assertTrue(session.isProcessAlive());

        service.terminateAllSessions();

        assertTrue(client.awaitClosed(5));
        assertFalse(session.isProcessAlive());
        assertEquals(0, service.activeSessionCount());
    }

    @Test
    void blockedStdinWriterDoesNotBlockClose() throws Exception {
        DeveloperConsoleService blockedService = new DeveloperConsoleService(modeService,
                List.of("/bin/sh", "-c", "sleep 60"), clock::get, TTL_MILLIS);
        RecordingClient client = new RecordingClient();
        try {
            DeveloperConsoleService.ConsoleSession session = assertTimeoutPreemptively(
                    Duration.ofSeconds(5), () -> blockedService.openSession(client));
            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
                for (int i = 0; i < 12; i++) {
                    session.write(new byte[64 * 1024]);
                }
            });
            Thread.sleep(200);
            assertTimeoutPreemptively(Duration.ofSeconds(5), session::close);

            assertTrue(client.awaitClosed(5));
            assertFalse(session.isProcessAlive());
            assertEquals(0, blockedService.activeSessionCount());
        } finally {
            blockedService.terminateAllSessions();
        }
    }

    @Test
    void blockedStdinWriterDoesNotBlockTeardown() throws Exception {
        DeveloperModeService localModeService = Mockito.mock(DeveloperModeService.class);
        when(localModeService.isActive()).thenReturn(true);
        DeveloperConsoleService localService = new DeveloperConsoleService(localModeService,
                List.of("/bin/sh", "-c", "sleep 60"), clock::get, TTL_MILLIS);
        org.mockito.ArgumentCaptor<Runnable> listenerCaptor =
                org.mockito.ArgumentCaptor.forClass(Runnable.class);
        Mockito.verify(localModeService).addTeardownListener(listenerCaptor.capture());

        RecordingClient client = new RecordingClient();
        try {
            DeveloperConsoleService.ConsoleSession session = localService.openSession(client);
            for (int i = 0; i < 12; i++) {
                session.write(new byte[64 * 1024]);
            }
            Thread.sleep(200);
            assertTimeoutPreemptively(Duration.ofSeconds(5), listenerCaptor.getValue()::run);

            assertTrue(client.awaitClosed(5));
            assertFalse(session.isProcessAlive());
            assertEquals(0, localService.activeSessionCount());
        } finally {
            localService.terminateAllSessions();
        }
    }

    @Test
    void fullInputQueueClosesSessionWithoutBlocking() throws Exception {
        DeveloperConsoleService blockedService = new DeveloperConsoleService(modeService,
                List.of("/bin/sh", "-c", "sleep 60"), clock::get, TTL_MILLIS);
        RecordingClient client = new RecordingClient();
        try {
            DeveloperConsoleService.ConsoleSession session = blockedService.openSession(client);
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                for (int i = 0; i < 200; i++) {
                    session.write(new byte[64 * 1024]);
                }
            });

            assertTrue(client.awaitClosed(5));
            assertTrue(waitUntil(() -> blockedService.activeSessionCount() == 0, 5));
            assertFalse(session.isProcessAlive());
        } finally {
            blockedService.terminateAllSessions();
        }
    }

    @Test
    void outputRelayWaitsForClientSendCompletion() throws Exception {
        ControlledClient client = new ControlledClient();
        DeveloperConsoleService.ConsoleSession session = service.openSession(client);
        try {
            byte[] first = "hello\n".getBytes(StandardCharsets.UTF_8);
            session.write(first);
            ControlledClient.PendingSend firstSend = client.awaitSend(5);
            assertNotNull(firstSend);
            assertArrayEquals(first, firstSend.data);

            byte[] second = "world\n".getBytes(StandardCharsets.UTF_8);
            session.write(second);
            assertNull(client.pollSend(300));

            firstSend.callback.succeed();
            ControlledClient.PendingSend secondSend = client.awaitSend(5);
            assertNotNull(secondSend);
            assertArrayEquals(second, secondSend.data);
            secondSend.callback.succeed();
        } finally {
            session.close();
        }
        assertTrue(client.awaitClosed(5));
        assertEquals(0, service.activeSessionCount());
    }

    @Test
    void sendFailureClosesSessionAndProcess() throws Exception {
        ControlledClient client = new ControlledClient();
        DeveloperConsoleService.ConsoleSession session = service.openSession(client);
        try {
            session.write("fail\n".getBytes(StandardCharsets.UTF_8));
            ControlledClient.PendingSend send = client.awaitSend(5);
            assertNotNull(send);

            send.callback.fail(new IOException("send failed"));

            assertTrue(client.awaitClosed(5));
            assertTrue(waitUntil(() -> !session.isProcessAlive(), 5));
            assertEquals(0, service.activeSessionCount());
        } finally {
            session.close();
        }
    }

    @Test
    void developerModeTeardownTerminatesOpenConsoleSessionsAndClearsTickets() throws Exception {
        DeveloperModeService localModeService = Mockito.mock(DeveloperModeService.class);
        when(localModeService.isActive()).thenReturn(true);
        DeveloperConsoleService localService = new DeveloperConsoleService(localModeService,
                List.of("/bin/cat"), clock::get, TTL_MILLIS);
        org.mockito.ArgumentCaptor<Runnable> listenerCaptor =
                org.mockito.ArgumentCaptor.forClass(Runnable.class);
        Mockito.verify(localModeService).addTeardownListener(listenerCaptor.capture());

        DeveloperConsoleTicket pendingTicket = localService.issueTicket(AppContext.ADMINCONSOLE);
        RecordingClient client = new RecordingClient();
        DeveloperConsoleService.ConsoleSession session = localService.openSession(client);
        assertTrue(session.isProcessAlive());

        listenerCaptor.getValue().run();

        assertFalse(localService.consumeTicket(pendingTicket.getTicket()));
        assertEquals(0, localService.pendingTicketCount());
        assertTrue(client.awaitClosed(5));
        assertFalse(session.isProcessAlive());
        assertEquals(0, localService.activeSessionCount());
    }

    @Test
    void websocketEndpointRelaysBinaryFramesAndRunsAlongsideRestRoutes() throws Exception {
        SSLContext serverContext = serverSslContext();
        SSLContext clientContext = trustAllClientContext();
        WebServer webServer = new WebServer(JsonHttpSerializer.standard())
                .setDeveloperConsoleService(service);
        RestController restController = new RestController();
        webServer.uri("/api/ping", restController)
                .action("ping", HttpMethod.GET)
                .name("test.ping.route")
                .noSerialization();
        WebServer.BoundConnector connector = webServer.bindHttps(0, serverContext);
        int port = connector.getLocalPort();
        try {
            HttpClient restClient = httpClient(clientContext);
            assertEquals("pong", get(restClient, port, "/api/ping"));

            DeveloperConsoleTicket ticket = service.issueTicket(AppContext.ADMINCONSOLE);
            CollectingListener listener = new CollectingListener();
            WebSocket webSocket = connect(clientContext, port, ticket.getTicket(), listener);

            byte[] payload = "echo me\n".getBytes(StandardCharsets.UTF_8);
            webSocket.sendBinary(ByteBuffer.wrap(payload), true).get(5, TimeUnit.SECONDS);
            assertArrayEquals(payload, listener.awaitBytes(payload.length, 5));

            byte[] second = "123456\n".getBytes(StandardCharsets.UTF_8);
            webSocket.sendBinary(ByteBuffer.wrap(second), true).get(5, TimeUnit.SECONDS);
            assertArrayEquals(second, listener.awaitBytes(second.length, 5));

            webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
            assertTrue(waitUntil(() -> service.activeSessionCount() == 0, 5));

            assertEquals("pong", get(restClient, port, "/api/ping"));
        } finally {
            connector.close();
            webServer.shutdown();
        }
    }

    @Test
    void websocketHandshakeRejectsMissingInvalidExpiredReusedAndInactiveTickets() throws Exception {
        SSLContext serverContext = serverSslContext();
        SSLContext clientContext = trustAllClientContext();
        WebServer webServer = new WebServer(JsonHttpSerializer.standard())
                .setDeveloperConsoleService(service);
        WebServer.BoundConnector connector = webServer.bindHttps(0, serverContext);
        int port = connector.getLocalPort();
        try {
            assertEquals(401, handshakeStatus(clientContext, port, null));
            assertEquals(401, handshakeStatus(clientContext, port, "invalid"));
            assertEquals(401, handshakeStatus(clientContext, port, "0".repeat(64)));

            DeveloperConsoleTicket expired = service.issueTicket(AppContext.ADMINCONSOLE);
            clock.addAndGet(TTL_MILLIS);
            assertEquals(401, handshakeStatus(clientContext, port, expired.getTicket()));

            DeveloperConsoleTicket inactiveTicket = service.issueTicket(AppContext.ADMINCONSOLE);
            when(modeService.isActive()).thenReturn(false);
            assertEquals(403, handshakeStatus(clientContext, port, inactiveTicket.getTicket()));
            when(modeService.isActive()).thenReturn(true);

            DeveloperConsoleTicket reusable = service.issueTicket(AppContext.ADMINCONSOLE);
            CollectingListener listener = new CollectingListener();
            WebSocket webSocket = connect(clientContext, port, reusable.getTicket(), listener);
            webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
            assertTrue(waitUntil(() -> service.activeSessionCount() == 0, 5));
            assertEquals(401, handshakeStatus(clientContext, port, reusable.getTicket()));
        } finally {
            connector.close();
            webServer.shutdown();
        }
    }

    @Test
    void nonUpgradeRequestIsRejectedWithoutConsumingTicket() throws Exception {
        SSLContext serverContext = serverSslContext();
        SSLContext clientContext = trustAllClientContext();
        WebServer webServer = new WebServer(JsonHttpSerializer.standard())
                .setDeveloperConsoleService(service);
        WebServer.BoundConnector connector = webServer.bindHttps(0, serverContext);
        int port = connector.getLocalPort();
        try {
            DeveloperConsoleTicket ticket = service.issueTicket(AppContext.ADMINCONSOLE);
            HttpResponse<String> response = httpClient(clientContext).send(
                    HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + port
                                    + DeveloperConsoleService.CONSOLE_PATH + "?ticket=" + ticket.getTicket()))
                            .timeout(Duration.ofSeconds(5))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            assertEquals(426, response.statusCode());
            assertTrue(service.consumeTicket(ticket.getTicket()));
        } finally {
            connector.close();
            webServer.shutdown();
        }
    }

    @Test
    void nonTlsWebSocketUpgradeIsRejectedWithoutConsumingTicket() throws Exception {
        WebServer webServer = new WebServer(JsonHttpSerializer.standard())
                .setDeveloperConsoleService(service);
        WebServer.BoundConnector connector = webServer.bindHttp(0);
        int port = connector.getLocalPort();
        try {
            DeveloperConsoleTicket ticket = service.issueTicket(AppContext.ADMINCONSOLE);
            String url = "ws://127.0.0.1:" + port + DeveloperConsoleService.CONSOLE_PATH
                    + "?ticket=" + ticket.getTicket();
            HttpClient client = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();
            int status = handshakeStatus(url, client);

            assertEquals(403, status);
            assertEquals(1, service.pendingTicketCount());
        } finally {
            connector.close();
            webServer.shutdown();
        }
    }

    @Test
    void websocketRejectsTicketWhenModeBecomesInactiveBeforeConnect() throws Exception {
        SSLContext serverContext = serverSslContext();
        SSLContext clientContext = trustAllClientContext();
        WebServer webServer = new WebServer(JsonHttpSerializer.standard())
                .setDeveloperConsoleService(service);
        WebServer.BoundConnector connector = webServer.bindHttps(0, serverContext);
        int port = connector.getLocalPort();
        try {
            DeveloperConsoleTicket ticket = service.issueTicket(AppContext.ADMINCONSOLE);
            when(modeService.isActive()).thenReturn(false);

            assertEquals(403, handshakeStatus(clientContext, port, ticket.getTicket()));
            assertTrue(service.pendingTicketCount() == 1);
        } finally {
            connector.close();
            webServer.shutdown();
        }
    }

    private static WebSocket connect(SSLContext sslContext, int port, String ticket,
                                     WebSocket.Listener listener) throws Exception {
        String url = "wss://127.0.0.1:" + port + DeveloperConsoleService.CONSOLE_PATH
                + (ticket == null ? "" : "?ticket=" + ticket);
        return httpClient(sslContext).newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .buildAsync(URI.create(url), listener)
                .get(5, TimeUnit.SECONDS);
    }

    private static int handshakeStatus(SSLContext sslContext, int port, String ticket) throws Exception {
        String url = "wss://127.0.0.1:" + port + DeveloperConsoleService.CONSOLE_PATH
                + (ticket == null ? "" : "?ticket=" + ticket);
        return handshakeStatus(url, httpClient(sslContext));
    }

    private static int handshakeStatus(String url, HttpClient client) throws Exception {
        try {
            WebSocket socket = client.newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .buildAsync(URI.create(url), new WebSocket.Listener() { })
                    .get(5, TimeUnit.SECONDS);
            socket.abort();
            return 101;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof CompletionException && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof WebSocketHandshakeException) {
                return ((WebSocketHandshakeException) cause).getResponse().statusCode();
            }
            throw e;
        }
    }

    private static String get(HttpClient client, int port, String path) throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + port + path))
                        .timeout(Duration.ofSeconds(5))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        return response.body();
    }

    private static HttpClient httpClient(SSLContext sslContext) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .sslContext(sslContext)
                .build();
    }

    private static boolean waitUntil(java.util.function.BooleanSupplier condition, long seconds)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(20);
        }
        return condition.getAsBoolean();
    }

    private static SSLContext trustAllClientContext() throws Exception {
        TrustManager[] trustAll = new TrustManager[]{
                new X509TrustManager() {
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType) {
                    }

                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType) {
                    }

                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }
        };
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trustAll, new SecureRandom());
        return context;
    }

    private static SSLContext serverSslContext() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("JKS");
        try (InputStream in = DeveloperConsoleServiceTest.class.getClassLoader()
                .getResourceAsStream("test-data/unit-test-https-localhost.jks")) {
            assertNotNull(in);
            keyStore.load(in, "unit-test".toCharArray());
        }
        javax.net.ssl.KeyManagerFactory factory = javax.net.ssl.KeyManagerFactory
                .getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keyStore, "unit-test".toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(), null, new SecureRandom());
        return context;
    }

    public static class RestController {
        public String ping(Request request, Response response) {
            return "pong";
        }
    }

    private static class RecordingClient implements DeveloperConsoleService.ConsoleClient {
        private final BlockingQueue<byte[]> chunks = new LinkedBlockingQueue<>();
        private final CountDownLatch closedLatch = new CountDownLatch(1);
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final AtomicInteger closeCount = new AtomicInteger(0);
        private final ByteArrayOutputStream received = new ByteArrayOutputStream();

        @Override
        public void sendBinary(byte[] data, DeveloperConsoleService.SendCallback callback) {
            chunks.add(data.clone());
            callback.succeed();
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                closedLatch.countDown();
            }
            closeCount.incrementAndGet();
        }

        byte[] awaitBytes(int count, long seconds) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
            synchronized (received) {
                while (received.size() < count) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        break;
                    }
                    byte[] chunk = chunks.poll(remaining, TimeUnit.NANOSECONDS);
                    if (chunk == null) {
                        break;
                    }
                    received.write(chunk);
                }
                byte[] all = received.toByteArray();
                byte[] result = new byte[Math.min(count, all.length)];
                System.arraycopy(all, 0, result, 0, result.length);
                byte[] rest = new byte[all.length - result.length];
                System.arraycopy(all, result.length, rest, 0, rest.length);
                received.reset();
                received.write(rest);
                return result;
            }
        }

        String awaitAllText(long seconds) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
            synchronized (received) {
                while (!closed.get() && System.nanoTime() < deadline) {
                    byte[] chunk = chunks.poll(50, TimeUnit.MILLISECONDS);
                    if (chunk != null) {
                        received.write(chunk);
                    }
                }
                byte[] chunk;
                while ((chunk = chunks.poll()) != null) {
                    received.write(chunk);
                }
                return received.toString(StandardCharsets.UTF_8);
            }
        }

        boolean awaitClosed(long seconds) throws InterruptedException {
            return closedLatch.await(seconds, TimeUnit.SECONDS);
        }

        boolean closed() {
            return closed.get();
        }

        int closeCount() {
            return closeCount.get();
        }
    }

    private static class ControlledClient implements DeveloperConsoleService.ConsoleClient {
        private final BlockingQueue<PendingSend> sends = new LinkedBlockingQueue<>();
        private final CountDownLatch closedLatch = new CountDownLatch(1);
        private final AtomicBoolean closed = new AtomicBoolean(false);

        @Override
        public void sendBinary(byte[] data, DeveloperConsoleService.SendCallback callback) {
            sends.add(new PendingSend(data.clone(), callback));
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                closedLatch.countDown();
            }
        }

        PendingSend awaitSend(long seconds) throws InterruptedException {
            return sends.poll(seconds, TimeUnit.SECONDS);
        }

        PendingSend pollSend(long milliseconds) throws InterruptedException {
            return sends.poll(milliseconds, TimeUnit.MILLISECONDS);
        }

        boolean awaitClosed(long seconds) throws InterruptedException {
            return closedLatch.await(seconds, TimeUnit.SECONDS);
        }

        private static final class PendingSend {
            private final byte[] data;
            private final DeveloperConsoleService.SendCallback callback;

            private PendingSend(byte[] data, DeveloperConsoleService.SendCallback callback) {
                this.data = data;
                this.callback = callback;
            }
        }
    }

    private static class CollectingListener implements WebSocket.Listener {
        private final BlockingQueue<byte[]> chunks = new LinkedBlockingQueue<>();
        private final ByteArrayOutputStream received = new ByteArrayOutputStream();
        private final CountDownLatch closed = new CountDownLatch(1);

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
            byte[] bytes = new byte[data.remaining()];
            data.get(bytes);
            chunks.add(bytes);
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            closed.countDown();
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            closed.countDown();
        }

        byte[] awaitBytes(int count, long seconds) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
            synchronized (received) {
                while (received.size() < count) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        break;
                    }
                    byte[] chunk = chunks.poll(remaining, TimeUnit.NANOSECONDS);
                    if (chunk == null) {
                        break;
                    }
                    received.write(chunk);
                }
                byte[] all = received.toByteArray();
                byte[] result = new byte[Math.min(count, all.length)];
                System.arraycopy(all, 0, result, 0, result.length);
                byte[] rest = new byte[all.length - result.length];
                System.arraycopy(all, result.length, rest, 0, rest.length);
                received.reset();
                received.write(rest);
                return result;
            }
        }

        boolean awaitClosed(long seconds) throws InterruptedException {
            return closed.await(seconds, TimeUnit.SECONDS);
        }
    }
}
