/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.service;

import org.eblocker.server.common.data.dns.DnsServerTestResult;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DnsServerTestServiceTest {

    @Test
    void reachableDnsServerAnswersProbe() throws Exception {
        try (UdpResponder responder = new UdpResponder(request -> dnsResponse(request, true, true))) {
            DnsServerTestService service = new DnsServerTestService(500);
            DnsServerTestResult result = service.test("  udp:127.0.0.1:" + responder.getPort() + " ");

            assertTrue(result.isReachable());
            assertNull(result.getError());
            assertTrue(result.getResponseTimeMs() >= 0);
            assertTrue(responder.getReceivedQueries() > 0);
        }
    }

    @Test
    void nonResponsiveServerReturnsTimeout() throws Exception {
        try (UdpResponder responder = new UdpResponder(request -> null)) {
            DnsServerTestService service = new DnsServerTestService(150);
            DnsServerTestResult result = service.test("udp:127.0.0.1:" + responder.getPort());

            assertFalse(result.isReachable());
            assertEquals("timeout", result.getError());
        }
    }

    @Test
    void nonDnsAnswerIsNotAcceptedAsDnsServer() throws Exception {
        try (UdpResponder responder = new UdpResponder(request -> dnsResponse(request, false, true))) {
            DnsServerTestService service = new DnsServerTestService(150);
            DnsServerTestResult result = service.test("udp:127.0.0.1:" + responder.getPort());

            assertFalse(result.isReachable());
            assertEquals("timeout", result.getError());

            responder.setHandler(request -> dnsResponse(request, true, false));
            DnsServerTestResult wrongId = service.test("udp:127.0.0.1:" + responder.getPort());
            assertFalse(wrongId.isReachable());
            assertEquals("timeout", wrongId.getError());
        }
    }

    @Test
    void invalidServerAddressesAreRejected() {
        DnsServerTestService service = new DnsServerTestService(150);
        for (String invalid : Arrays.asList(null, "", "   ", "not-an-ip", "999.1.1.1",
                "udp:127.0.0.1:notaport", "udp:127.0.0.1:70000")) {
            assertThrows(IllegalArgumentException.class, () -> service.test(invalid), String.valueOf(invalid));
        }
    }

    private static byte[] dnsResponse(byte[] request, boolean setId, boolean setResponseFlag) {
        byte[] response = new byte[12];
        response[0] = request[0];
        response[1] = request[1];
        if (!setId) {
            response[0] = (byte) (request[0] ^ 0xff);
        }
        response[2] = (byte) (setResponseFlag ? 0x81 : 0x01);
        response[3] = (byte) 0x80;
        return response;
    }

    private static class UdpResponder implements AutoCloseable {
        private final DatagramSocket socket;
        private final Thread thread;
        private volatile Function<byte[], byte[]> handler;
        private volatile int receivedQueries;
        private volatile boolean closed;

        UdpResponder(Function<byte[], byte[]> handler) throws IOException {
            this.handler = handler;
            this.socket = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"));
            this.socket.setSoTimeout(100);
            this.thread = new Thread(this::run, "dns-test-responder");
            this.thread.setDaemon(true);
            this.thread.start();
        }

        int getPort() {
            return socket.getLocalPort();
        }

        int getReceivedQueries() {
            return receivedQueries;
        }

        void setHandler(Function<byte[], byte[]> handler) {
            this.handler = handler;
        }

        private void run() {
            byte[] buffer = new byte[512];
            while (!closed) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);
                    receivedQueries++;
                    byte[] request = Arrays.copyOf(packet.getData(), packet.getLength());
                    byte[] response = handler.apply(request);
                    if (response != null) {
                        socket.send(new DatagramPacket(response, response.length, packet.getSocketAddress()));
                    }
                } catch (java.net.SocketTimeoutException e) {
                    // check closed flag and continue
                } catch (IOException e) {
                    if (!closed) {
                        break;
                    }
                }
            }
        }

        @Override
        public void close() {
            closed = true;
            socket.close();
            try {
                thread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
