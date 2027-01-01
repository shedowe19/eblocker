package org.eblocker.server.common.tor;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorTcpEgressProbeServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    private interface ServerBehavior {
        void handle(Socket socket) throws Exception;
    }

    private static final class FakeTransPort implements AutoCloseable {
        final ServerSocket server;
        final AtomicReference<String> request = new AtomicReference<>();
        final CountDownLatch handled = new CountDownLatch(1);
        final Thread thread;

        FakeTransPort(ServerBehavior behavior) throws Exception {
            server = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
            thread = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(
                            socket.getInputStream(), StandardCharsets.US_ASCII));
                    StringBuilder requestLine = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        requestLine.append(line).append('\n');
                        if (line.isEmpty()) {
                            break;
                        }
                    }
                    request.set(requestLine.toString());
                    behavior.handle(socket);
                } catch (Exception ignored) {
                    // test asserts via result
                } finally {
                    handled.countDown();
                }
            }, "fake-transport");
            thread.setDaemon(true);
            thread.start();
        }

        int port() {
            return server.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            server.close();
            thread.join(2000);
        }
    }

    @Test
    void classifies2xxAsOverTorAndSendsOnlyConnectForEblockerEndpoint() throws Exception {
        try (FakeTransPort transport = new FakeTransPort(socket -> {
            OutputStream out = socket.getOutputStream();
            out.write("HTTP/1.0 200 OK\r\nTor-Capabilities: \r\nVia: tor/1.0 tor-network (tor 0.4.9.18)\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
        })) {
            TorTcpEgressProbeService service = new TorTcpEgressProbeService("127.0.0.1", transport.port());
            assertTrue(service.isAvailable());
            TorPathProbeService.TcpProbeResult result = service.probe("ipv4.eblocker.org", 443, 1000);
            assertTrue(result.connected);
            assertEquals("over_tor", result.outcome);
            assertTrue(transport.handled.await(2, TimeUnit.SECONDS));
            String request = transport.request.get();
            assertNotNull(request);
            assertTrue(request.startsWith("CONNECT ipv4.eblocker.org:443 HTTP/1.1\n"), request);
            assertFalse(request.contains("GET "), request);
        }
    }

    @Test
    void classifiesResetAndEofFromTunnelAsFailedHonestly() throws Exception {
        try (FakeTransPort transport = new FakeTransPort(socket -> {
            socket.setSoLinger(true, 0);
            socket.close();
        })) {
            TorTcpEgressProbeService service = new TorTcpEgressProbeService("127.0.0.1", transport.port());
            TorPathProbeService.TcpProbeResult reset = service.probe("ipv4.eblocker.org", 443, 500);
            assertFalse(reset.connected);
            assertEquals("failed", reset.outcome);
            assertTrue("connection_error".equals(reset.reason) || "invalid_response".equals(reset.reason),
                    reset.reason);
        }
        try (FakeTransPort transport = new FakeTransPort(socket -> socket.close())) {
            TorTcpEgressProbeService service = new TorTcpEgressProbeService("127.0.0.1", transport.port());
            TorPathProbeService.TcpProbeResult eof = service.probe("ipv4.eblocker.org", 443, 500);
            assertFalse(eof.connected);
            assertEquals("failed", eof.outcome);
            assertEquals("invalid_response", eof.reason);
        }
    }

    @Test
    void classifies5xxAsBlockedAndRefusedAndTimeoutHonestly() throws Exception {
        try (FakeTransPort transport = new FakeTransPort(socket -> {
            OutputStream out = socket.getOutputStream();
            out.write("HTTP/1.1 501 Not Implemented\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
        })) {
            TorTcpEgressProbeService service = new TorTcpEgressProbeService("127.0.0.1", transport.port());
            TorPathProbeService.TcpProbeResult result = service.probe("ipv4.eblocker.org", 443, 500);
            assertFalse(result.connected);
            assertEquals("blocked", result.outcome);
            assertEquals("trans_port_rejected", result.reason);
        }
        try (FakeTransPort transport = new FakeTransPort(socket -> {
            OutputStream out = socket.getOutputStream();
            out.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
        })) {
            TorTcpEgressProbeService service = new TorTcpEgressProbeService("127.0.0.1", transport.port());
            TorPathProbeService.TcpProbeResult result = service.probe("ipv4.eblocker.org", 443, 500);
            assertEquals("blocked", result.outcome);
            assertEquals("trans_port_rejected", result.reason);
        }
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            closedPort = socket.getLocalPort();
        }
        TorPathProbeService.TcpProbeResult refused = new TorTcpEgressProbeService("127.0.0.1", closedPort)
                .probe("ipv4.eblocker.org", 443, 500);
        assertFalse(refused.connected);
        assertEquals("blocked", refused.outcome);
        assertEquals("refused", refused.reason);

        try (FakeTransPort transport = new FakeTransPort(socket -> Thread.sleep(600))) {
            TorTcpEgressProbeService service = new TorTcpEgressProbeService("127.0.0.1", transport.port());
            TorPathProbeService.TcpProbeResult timeout = service.probe("ipv4.eblocker.org", 443, 250);
            assertFalse(timeout.connected);
            assertEquals("blocked", timeout.outcome);
            assertEquals("timeout", timeout.reason);
        }
    }

    @Test
    void classifiesMalformedResponseInvalidTargetAndUnconfiguredPort() throws Exception {
        try (FakeTransPort transport = new FakeTransPort(socket -> {
            OutputStream out = socket.getOutputStream();
            out.write("NOT-HTTP\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
        })) {
            TorTcpEgressProbeService service = new TorTcpEgressProbeService("127.0.0.1", transport.port());
            TorPathProbeService.TcpProbeResult result = service.probe("ipv4.eblocker.org", 443, 500);
            assertFalse(result.connected);
            assertEquals("failed", result.outcome);
            assertEquals("invalid_response", result.reason);
        }
        TorTcpEgressProbeService configured = new TorTcpEgressProbeService("127.0.0.1", 1);
        TorPathProbeService.TcpProbeResult invalid = configured.probe("example.com", 443, 500);
        assertEquals("failed", invalid.outcome);
        assertEquals("invalid_target", invalid.reason);

        TorTcpEgressProbeService unconfigured = new TorTcpEgressProbeService(0);
        assertFalse(unconfigured.isAvailable());
        TorPathProbeService.TcpProbeResult unavailable = unconfigured.probe("ipv4.eblocker.org", 443, 500);
        assertEquals("unsupported", unavailable.outcome);
        assertEquals("trans_port_unavailable", unavailable.reason);
    }

    @Test
    void pathAndStrictAbortProbesIncludeTorTransportRowAndRespectBudget() {
        TorPathProbeService.DnsProbe dns = (name, type, timeout) -> "error: timeout";
        TorPathProbeService.TcpProbe tcp = (target, port, family, timeout) ->
                new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout");
        AtomicReference<Integer> seenTimeout = new AtomicReference<>();
        TorPathProbeService.TorTransportProbe transport = (target, port, timeout) -> {
            seenTimeout.set(timeout);
            assertEquals("ipv4.eblocker.org", target);
            assertEquals(443, port);
            return new TorPathProbeService.TcpProbeResult(true, "over_tor", null);
        };
        TorPathProbeService service = new TorPathProbeService(dns, tcp, transport, () -> true,
                2000, CLOCK, "ipv4.eblocker.org", "ipv6.eblocker.org");
        ProbeControl control = new ProbeControl(CLOCK, CLOCK.millis() + 600);
        List<TorProbeRow> pathRows = service.probeFamilies("path", false, control);
        assertEquals(5, pathRows.size());
        TorProbeRow transportRow = pathRows.get(4);
        assertEquals("tor_transport", transportRow.method);
        assertEquals("tor_path", transportRow.scope);
        assertEquals("ipv4", transportRow.family);
        assertEquals("over_tor", transportRow.outcome);
        assertFalse(transportRow.directAnswer);
        assertNotNull(transportRow.latencyMs);
        assertTrue(seenTimeout.get() >= 50 && seenTimeout.get() <= 600, "timeout=" + seenTimeout.get());

        List<TorProbeRow> abortRows = service.probeFamilies("strict_abort", true, control);
        assertEquals(5, abortRows.size());
        assertEquals("tor_transport", abortRows.get(4).method);
        assertEquals("over_tor", abortRows.get(4).outcome);
        assertFalse(abortRows.get(4).directAnswer);
    }

    @Test
    void pathProbeOmitsTorTransportWhenNotWiredOrAborted() {
        TorPathProbeService.DnsProbe dns = (name, type, timeout) -> "1.0.0.0 60 IN A 192.0.2.1\n";
        TorPathProbeService.TcpProbe tcp = (target, port, family, timeout) ->
                new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout");
        TorPathProbeService legacy = new TorPathProbeService(dns, tcp, () -> true, 500, CLOCK,
                "ipv4.eblocker.org", "ipv6.eblocker.org");
        assertEquals(4, legacy.probeFamilies("path", false,
                new ProbeControl(CLOCK, CLOCK.millis() + 30_000)).size());

        AtomicReference<Boolean> called = new AtomicReference<>(false);
        TorPathProbeService.TorTransportProbe transport = (target, port, timeout) -> {
            called.set(true);
            return new TorPathProbeService.TcpProbeResult(true, "over_tor", null);
        };
        TorPathProbeService service = new TorPathProbeService(dns, tcp, transport, () -> true,
                500, CLOCK, "ipv4.eblocker.org", "ipv6.eblocker.org");
        ProbeControl aborted = new ProbeControl(CLOCK, CLOCK.millis() + 30_000);
        aborted.requestAbort("cancel");
        List<TorProbeRow> rows = service.probeFamilies("path", false, aborted);
        assertEquals(1, rows.size());
        assertFalse(called.get());
    }
}
