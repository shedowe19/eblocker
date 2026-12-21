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

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.dns.DnsServerTestResult;
import org.eblocker.server.common.data.dns.NameServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * Checks whether a configured DNS server is reachable by sending a single UDP DNS query.
 *
 * Any valid DNS response (including NXDOMAIN, SERVFAIL or REFUSED) counts as reachable,
 * because a non-DNS server typically does not answer UDP packets at all. The check is
 * intentionally best effort and bounded by a short timeout.
 */
@Singleton
public class DnsServerTestService {
    private static final Logger log = LoggerFactory.getLogger(DnsServerTestService.class);
    public static final int DEFAULT_TIMEOUT_MILLIS = 2000;

    private static final String QUERY_NAME = "example.com";

    private final int timeoutMillis;

    @Inject
    public DnsServerTestService() {
        this(DEFAULT_TIMEOUT_MILLIS);
    }

    DnsServerTestService(int timeoutMillis) {
        this.timeoutMillis = timeoutMillis;
    }

    public DnsServerTestResult test(String server) {
        if (server == null || server.trim().isEmpty()) {
            throw new IllegalArgumentException("DNS server address is required");
        }
        try {
            return test(NameServer.parse(server.trim()));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid DNS server address: " + server, e);
        }
    }

    DnsServerTestResult test(NameServer nameServer) {
        int queryId = ThreadLocalRandom.current().nextInt(0x10000);
        byte[] query = buildQuery(queryId);
        long start = System.nanoTime();
        try (DatagramSocket socket = new DatagramSocket()) {
            InetAddress address = InetAddress.getByAddress(nameServer.getAddress().getAddress());
            socket.connect(new InetSocketAddress(address, nameServer.getPort()));
            socket.send(new DatagramPacket(query, query.length));

            long deadline = start + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
            byte[] buffer = new byte[512];
            while (true) {
                long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0) {
                    return failure(start, "timeout");
                }
                int remainingMillis = (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
                socket.setSoTimeout(remainingMillis);
                DatagramPacket response = new DatagramPacket(buffer, buffer.length);
                socket.receive(response);
                if (isValidResponse(buffer, response.getLength(), queryId)) {
                    return new DnsServerTestResult(true, elapsedMillis(start), null);
                }
            }
        } catch (SocketTimeoutException e) {
            return failure(start, "timeout");
        } catch (IOException e) {
            log.debug("DNS server {} did not answer", nameServer, e);
            return failure(start, "unreachable");
        }
    }

    private DnsServerTestResult failure(long start, String error) {
        return new DnsServerTestResult(false, elapsedMillis(start), error);
    }

    private long elapsedMillis(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private static boolean isValidResponse(byte[] buffer, int length, int expectedId) {
        if (length < 12) {
            return false;
        }
        int id = ((buffer[0] & 0xff) << 8) | (buffer[1] & 0xff);
        boolean isResponse = (buffer[2] & 0x80) != 0;
        return id == expectedId && isResponse;
    }

    private static byte[] buildQuery(int id) {
        byte[] name = encodeName(QUERY_NAME);
        ByteBuffer query = ByteBuffer.allocate(12 + name.length + 4);
        query.putShort((short) id);
        query.putShort((short) 0x0100); // standard query, recursion desired
        query.putShort((short) 1); // QDCOUNT
        query.putShort((short) 0);
        query.putShort((short) 0);
        query.putShort((short) 0);
        query.put(name);
        query.putShort((short) 1); // QTYPE A
        query.putShort((short) 1); // QCLASS IN
        return query.array();
    }

    private static byte[] encodeName(String name) {
        String[] labels = name.split("\\.");
        int length = 1;
        for (String label : labels) {
            length += 1 + label.getBytes(StandardCharsets.US_ASCII).length;
        }
        ByteBuffer buffer = ByteBuffer.allocate(length);
        for (String label : labels) {
            byte[] bytes = label.getBytes(StandardCharsets.US_ASCII);
            buffer.put((byte) bytes.length);
            buffer.put(bytes);
        }
        buffer.put((byte) 0);
        return buffer.array();
    }
}
