package org.eblocker.server.common.developer;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DeveloperDnsQueryServiceTest {

    @Test
    void queriesARecordAgainstLocalUdpServer() throws Exception {
        String result = queryWithFakeServer("example.com", "A", 0, 1, new byte[]{1, 2, 3, 4});

        assertTrue(result.contains("example.com."), result);
        assertTrue(result.contains(" 300 IN A 1.2.3.4"), result);
    }

    @Test
    void queriesAaaaRecordAgainstLocalUdpServer() throws Exception {
        byte[] ipv6 = new byte[16];
        ipv6[0] = 0x20;
        ipv6[1] = 0x01;
        ipv6[2] = 0x0d;
        ipv6[3] = (byte) 0xb8;
        ipv6[15] = 0x01;
        String expected = InetAddress.getByAddress(ipv6).getHostAddress();

        String result = queryWithFakeServer("example.com", "aaaa", 0, 28, ipv6);

        assertTrue(result.contains("example.com."), result);
        assertTrue(result.contains(" 300 IN AAAA " + expected), result);
    }

    @Test
    void queriesMxRecord() throws Exception {
        ByteArrayOutputStream rdata = new ByteArrayOutputStream();
        rdata.write(0);
        rdata.write(10);
        writeName(rdata, "mail.example.com");

        String result = queryWithFakeServer("example.com", "MX", 0, 15, rdata.toByteArray());

        assertTrue(result.contains(" 300 IN MX 10 mail.example.com."), result);
    }

    @Test
    void queriesTxtRecord() throws Exception {
        byte[] text = "v=spf1 -all".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream rdata = new ByteArrayOutputStream();
        rdata.write(text.length);
        rdata.write(text);

        String result = queryWithFakeServer("example.com", "TXT", 0, 16, rdata.toByteArray());

        assertTrue(result.contains(" 300 IN TXT \"v=spf1 -all\""), result);
    }

    @Test
    void reportsNxdomainAsError() throws Exception {
        String result = queryWithFakeServer("missing.example", "A", 3, 1, new byte[0]);

        assertTrue(result.toLowerCase().contains("nxdomain"), result);
    }

    @Test
    void rejectsInvalidTypes() {
        DeveloperDnsQueryService service = new DeveloperDnsQueryService(5300);
        for (String type : new String[]{"SOA", "PTR", "ANY", "A;id", "AA", ""}) {
            if ("".equals(type)) {
                continue;
            }
            assertThrows(IllegalArgumentException.class, () -> service.query("example.com", type), type);
        }
        assertThrows(IllegalArgumentException.class, () -> service.query("example.com", "A "));
    }

    @Test
    void rejectsInvalidNames() {
        DeveloperDnsQueryService service = new DeveloperDnsQueryService(5300);
        String tooLongLabel = "a".repeat(64) + ".com";
        String tooLongName = ("a".repeat(60) + ".").repeat(5) + "com";
        for (String name : new String[]{null, "", " ", ".", "example..com", ".example.com",
                "-example.com", "example-.com", "bad name.com", "example.com;id",
                tooLongLabel, tooLongName, "example.com\n"}) {
            assertThrows(IllegalArgumentException.class, () -> service.query(name, "A"), String.valueOf(name));
        }
    }

    private String queryWithFakeServer(String name, String type, int rcode, int answerType, byte[] rdata)
            throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (DatagramSocket server = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"))) {
            int port = server.getLocalPort();
            Thread thread = new Thread(() -> {
                try {
                    server.setSoTimeout(5000);
                    byte[] buffer = new byte[512];
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    server.receive(packet);
                    byte[] query = new byte[packet.getLength()];
                    System.arraycopy(packet.getData(), 0, query, 0, packet.getLength());

                    int qEnd = 12;
                    while (query[qEnd] != 0) {
                        qEnd += 1 + (query[qEnd] & 0xff);
                    }
                    qEnd += 1;
                    int questionEnd = qEnd + 4;
                    int qtype = ((query[qEnd] & 0xff) << 8) | (query[qEnd + 1] & 0xff);

                    ByteArrayOutputStream response = new ByteArrayOutputStream();
                    response.write(query[0]);
                    response.write(query[1]);
                    writeUint16(response, 0x8180 | (rcode & 0x0f));
                    writeUint16(response, 1);
                    int answerCount = rcode == 0 ? 1 : 0;
                    writeUint16(response, answerCount);
                    writeUint16(response, 0);
                    writeUint16(response, 0);
                    response.write(query, 12, questionEnd - 12);
                    if (answerCount == 1) {
                        response.write(0xc0);
                        response.write(0x0c);
                        writeUint16(response, answerType == 0 ? qtype : answerType);
                        writeUint16(response, 1);
                        response.write(0);
                        response.write(0);
                        writeUint16(response, 300);
                        writeUint16(response, rdata.length);
                        response.write(rdata);
                    }
                    byte[] answer = response.toByteArray();
                    server.send(new DatagramPacket(answer, answer.length, packet.getAddress(), packet.getPort()));
                } catch (Throwable t) {
                    failure.set(t);
                }
            });
            thread.start();
            try {
                DeveloperDnsQueryService service = new DeveloperDnsQueryService(port);
                return service.query(name, type);
            } finally {
                thread.join(5000);
            }
        } finally {
            if (failure.get() != null) {
                throw new AssertionError("fake server failed", failure.get());
            }
        }
    }

    private static void writeName(ByteArrayOutputStream out, String name) {
        for (String label : name.split("\\.")) {
            byte[] bytes = label.getBytes(StandardCharsets.US_ASCII);
            out.write(bytes.length);
            out.write(bytes, 0, bytes.length);
        }
        out.write(0);
    }

    private static void writeUint16(ByteArrayOutputStream out, int value) {
        out.write((value >> 8) & 0xff);
        out.write(value & 0xff);
    }
}
