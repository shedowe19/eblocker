/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with the
 * License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations
 * under the License.
 */
package org.eblocker.lists.util;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

public class DefaultHttpClientRetryTest {
    private HttpServer server;
    private String baseUrl;
    private final HttpClient client = new DefaultHttpClient();

    @Before
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void tearDown() {
        server.stop(0);
    }

    @Test
    public void retriesTransient404And503() throws IOException {
        assertRetriesThenSucceeds(404);
        assertRetriesThenSucceeds(503);
    }

    private void assertRetriesThenSucceeds(int firstStatus) throws IOException {
        AtomicInteger attempts = new AtomicInteger();
        server.createContext("/retry-" + firstStatus, exchange -> {
            int attempt = attempts.incrementAndGet();
            byte[] body = (attempt == 1 ? "unavailable" : "ok").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(attempt == 1 ? firstStatus : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        try (InputStream in = client.download(baseUrl + "/retry-" + firstStatus, "", "")) {
            Assert.assertEquals("ok", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        Assert.assertEquals(2, attempts.get());
    }

    @Test
    public void doesNotRetryUnauthorized() {
        AtomicInteger attempts = new AtomicInteger();
        server.createContext("/unauthorized", exchange -> {
            attempts.incrementAndGet();
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        try {
            client.download(baseUrl + "/unauthorized", "", "");
            Assert.fail("expected IOException");
        } catch (IOException expected) {
            Assert.assertTrue(expected.getMessage().contains("Status 401"));
        }
        Assert.assertEquals(1, attempts.get());
    }
}
