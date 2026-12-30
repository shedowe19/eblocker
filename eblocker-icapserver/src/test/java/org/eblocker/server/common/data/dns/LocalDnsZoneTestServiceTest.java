package org.eblocker.server.common.data.dns;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalDnsZoneTestServiceTest {

    @Test
    void resolvesAnswerOverUdp() throws Exception {
        try (MockDnsServer server = new MockDnsServer(request -> answerA(request, "192.168.1.50"), null)) {
            LocalDnsZoneTestService service = new LocalDnsZoneTestService(500);
            LocalDnsZone rule = rule("fritz.box", "127.0.0.1", server.port());
            LocalDnsZoneTestResult result = service.test(rule, "device.fritz.box.", "A");

            assertTrue(result.isSuccess());
            assertEquals("ok", result.getStatus());
            assertEquals("NOERROR", result.getRcode());
            assertEquals(0, result.getRcodeValue());
            assertEquals(1, result.getAnswers().size());
            assertEquals("device.fritz.box.", result.getAnswers().get(0).getName());
            assertEquals("A", result.getAnswers().get(0).getType());
            assertEquals("192.168.1.50", result.getAnswers().get(0).getData());
            assertEquals(30, result.getAnswers().get(0).getTtl());
            assertEquals("127.0.0.1:" + server.port(), result.getTarget());
            assertEquals("udp", result.getProtocol());
            assertTrue(result.getLatencyMs() >= 0);
            assertNull(result.getError());
        }
    }

    @Test
    void parsesTxtAndNxdomain() throws Exception {
        try (MockDnsServer server = new MockDnsServer(request -> {
            int qtype = questionType(request);
            if (qtype == 16) {
                return answerTxt(request, "hello");
            }
            return answerRcode(request, 3);
        }, null)) {
            LocalDnsZoneTestService service = new LocalDnsZoneTestService(500);
            LocalDnsZone rule = rule("fritz.box", "127.0.0.1", server.port());
            LocalDnsZoneTestResult txt = service.test(rule, "device.fritz.box.", "TXT");
            assertTrue(txt.isSuccess());
            assertEquals("ok", txt.getStatus());
            assertEquals("\"hello\"", txt.getAnswers().get(0).getData());

            LocalDnsZoneTestResult nx = service.test(rule, "missing.fritz.box.", "A");
            assertTrue(nx.isSuccess());
            assertEquals("nxdomain", nx.getStatus());
            assertEquals("NXDOMAIN", nx.getRcode());
            assertEquals(3, nx.getRcodeValue());
            assertTrue(nx.getAnswers().isEmpty());
        }
    }

    @Test
    void usesTcpWhenUdpResponseIsTruncated() throws Exception {
        try (MockDnsServer server = new MockDnsServer(
                request -> truncated(request),
                request -> answerA(request, "192.168.1.60"))) {
            LocalDnsZoneTestService service = new LocalDnsZoneTestService(500);
            LocalDnsZone rule = rule("fritz.box", "127.0.0.1", server.port());
            LocalDnsZoneTestResult result = service.test(rule, "device.fritz.box.", "A");
            assertTrue(result.isSuccess());
            assertEquals("tcp", result.getProtocol());
            assertEquals(1, result.getAnswers().size());
            assertEquals("192.168.1.60", result.getAnswers().get(0).getData());
            assertTrue(server.tcpQueries() >= 1);
        }
    }

    @Test
    void reportsTimeout() throws Exception {
        try (MockDnsServer server = new MockDnsServer(request -> null, null)) {
            LocalDnsZoneTestService service = new LocalDnsZoneTestService(100);
            LocalDnsZone rule = rule("fritz.box", "127.0.0.1", server.port());
            LocalDnsZoneTestResult result = service.test(rule, "device.fritz.box.", "A");
            assertFalse(result.isSuccess());
            assertEquals("timeout", result.getStatus());
            assertEquals("timeout", result.getError());
            assertTrue(result.getLatencyMs() >= 0);
        }
    }

    @Test
    void reportsServfailAsFailure() throws Exception {
        try (MockDnsServer server = new MockDnsServer(request -> answerRcode(request, 2), null)) {
            LocalDnsZoneTestService service = new LocalDnsZoneTestService(500);
            LocalDnsZone rule = rule("fritz.box", "127.0.0.1", server.port());
            LocalDnsZoneTestResult result = service.test(rule, "device.fritz.box.", "A");
            assertFalse(result.isSuccess());
            assertEquals("servfail", result.getStatus());
            assertEquals("servfail", result.getError());
        }
    }

    private static LocalDnsZone rule(String zone, String target, int port) {
        LocalDnsZone rule = new LocalDnsZone();
        rule.setEnabled(true);
        rule.setZone(zone);
        rule.setTargetAddress(target);
        rule.setPort(port);
        return LocalDnsZoneValidator.validateAndNormalize(rule, java.util.Collections.emptySet());
    }

    private static int questionType(byte[] query) {
        int offset = skipQuestionName(query, 12);
        return ((query[offset] & 0xff) << 8) | (query[offset + 1] & 0xff);
    }

    private static int skipQuestionName(byte[] msg, int offset) {
        while (offset < msg.length) {
            int len = msg[offset] & 0xff;
            if (len == 0) {
                return offset + 1;
            }
            offset += 1 + len;
        }
        throw new IllegalArgumentException("malformed question");
    }

    private static byte[] header(byte[] query, int flags, int ancount) {
        byte[] response = new byte[12];
        response[0] = query[0];
        response[1] = query[1];
        response[2] = (byte) (flags >> 8);
        response[3] = (byte) flags;
        response[4] = 0;
        response[5] = 1;
        response[6] = (byte) (ancount >> 8);
        response[7] = (byte) ancount;
        return response;
    }

    private static byte[] appendQuestion(ByteArrayOutputStream out, byte[] query) {
        int qEnd = skipQuestionName(query, 12) + 4;
        out.write(query, 12, qEnd - 12);
        return out.toByteArray();
    }

    private static byte[] answerRcode(byte[] query, int rcode) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(header(query, 0x8180 | (rcode & 0x0f), 0));
        appendQuestion(out, query);
        return out.toByteArray();
    }

    private static byte[] truncated(byte[] query) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(header(query, 0x8380, 0));
        appendQuestion(out, query);
        return out.toByteArray();
    }

    private static byte[] answerA(byte[] query, String ip) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(header(query, 0x8180, 1));
        appendQuestion(out, query);
        try {
            out.write(0xc0);
            out.write(0x0c);
            write16(out, 1);
            write16(out, 1);
            write32(out, 30);
            write16(out, 4);
            out.writeBytes(InetAddress.getByName(ip).getAddress());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return out.toByteArray();
    }

    private static byte[] answerTxt(byte[] query, String text) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(header(query, 0x8180, 1));
        appendQuestion(out, query);
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.write(0xc0);
        out.write(0x0c);
        write16(out, 16);
        write16(out, 1);
        write32(out, 30);
        write16(out, bytes.length + 1);
        out.write(bytes.length);
        out.writeBytes(bytes);
        return out.toByteArray();
    }

    private static void write16(ByteArrayOutputStream out, int value) {
        out.write((value >> 8) & 0xff);
        out.write(value & 0xff);
    }

    private static void write32(ByteArrayOutputStream out, long value) {
        out.write((int) ((value >> 24) & 0xff));
        out.write((int) ((value >> 16) & 0xff));
        out.write((int) ((value >> 8) & 0xff));
        out.write((int) (value & 0xff));
    }

    private interface Responder {
        byte[] respond(byte[] request);
    }

    private static final class MockDnsServer implements AutoCloseable {
        private final DatagramSocket udpSocket;
        private final ServerSocket tcpServer;
        private final Thread udpThread;
        private final Thread tcpThread;
        private final AtomicInteger tcpCount = new AtomicInteger();
        private volatile boolean closed;

        MockDnsServer(Responder udpResponder, Responder tcpResponder) throws IOException {
            udpSocket = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"));
            udpSocket.setSoTimeout(100);
            ServerSocket tempTcp = null;
            if (tcpResponder != null) {
                try {
                    tempTcp = new ServerSocket();
                    tempTcp.setReuseAddress(true);
                    tempTcp.bind(new InetSocketAddress("127.0.0.1", udpSocket.getLocalPort()));
                } catch (IOException e) {
                    udpSocket.close();
                    throw e;
                }
            }
            tcpServer = tempTcp;
            udpThread = new Thread(() -> runUdp(udpResponder), "mock-dns-udp");
            udpThread.setDaemon(true);
            udpThread.start();
            if (tcpServer != null) {
                tcpThread = new Thread(() -> runTcp(tcpResponder), "mock-dns-tcp");
                tcpThread.setDaemon(true);
                tcpThread.start();
            } else {
                tcpThread = null;
            }
        }

        int port() {
            return udpSocket.getLocalPort();
        }

        int tcpQueries() {
            return tcpCount.get();
        }

        private void runUdp(Responder responder) {
            byte[] buffer = new byte[4096];
            while (!closed) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    udpSocket.receive(packet);
                    byte[] request = Arrays.copyOf(packet.getData(), packet.getLength());
                    byte[] response = responder.respond(request);
                    if (response != null) {
                        udpSocket.send(new DatagramPacket(response, response.length, packet.getSocketAddress()));
                    }
                } catch (SocketTimeoutException e) {
                    // poll closed flag
                } catch (IOException e) {
                    if (!closed) {
                        break;
                    }
                }
            }
        }

        private void runTcp(Responder responder) {
            while (!closed) {
                try (Socket socket = tcpServer.accept()) {
                    tcpCount.incrementAndGet();
                    socket.setSoTimeout(500);
                    DataInputStream in = new DataInputStream(socket.getInputStream());
                    int length = in.readUnsignedShort();
                    byte[] request = new byte[length];
                    in.readFully(request);
                    byte[] response = responder.respond(request);
                    if (response != null) {
                        OutputStream out = socket.getOutputStream();
                        out.write((response.length >> 8) & 0xff);
                        out.write(response.length & 0xff);
                        out.write(response);
                        out.flush();
                    }
                } catch (SocketTimeoutException e) {
                    // accept timeout not set; ignore
                } catch (IOException e) {
                    if (!closed) {
                        break;
                    }
                }
            }
        }

        @Override
        public void close() throws IOException {
            closed = true;
            udpSocket.close();
            if (tcpServer != null) {
                tcpServer.close();
            }
            try {
                udpThread.join(1000);
                if (tcpThread != null) {
                    tcpThread.join(1000);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
