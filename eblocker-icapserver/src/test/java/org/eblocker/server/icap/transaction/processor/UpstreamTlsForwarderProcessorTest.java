/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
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
package org.eblocker.server.icap.transaction.processor;

import ch.mimo.netty.handler.codec.icap.DefaultIcapRequest;
import ch.mimo.netty.handler.codec.icap.IcapHeaders;
import ch.mimo.netty.handler.codec.icap.IcapMethod;
import ch.mimo.netty.handler.codec.icap.IcapVersion;
import com.sun.net.httpserver.HttpServer;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.icap.ch.mimo.icap.IcapTransaction;
import org.eblocker.server.icap.transaction.processor.filter.PatternBlockerUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class UpstreamTlsForwarderProcessorTest {

    private HttpServer server;
    private int serverPort;
    private DeviceService deviceService;
    private BaseURLs baseURLs;
    private PatternBlockerUtils patternBlockerUtils;
    private Session session;
    private Device device;
    private UpstreamTlsForwarderProcessor processor;
    private CountDownLatch releaseServerResponse;

    @BeforeEach
    public void setUp() throws IOException {
        releaseServerResponse = new CountDownLatch(1);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverPort = server.getAddress().getPort();
        server.start();

        deviceService = mock(DeviceService.class);
        baseURLs = mock(BaseURLs.class);
        patternBlockerUtils = mock(PatternBlockerUtils.class);
        session = mock(Session.class);
        device = mock(Device.class);

        when(session.getDeviceId()).thenReturn("dev1");
        when(session.getShortId()).thenReturn("s1");
        when(deviceService.getDeviceById("dev1")).thenReturn(device);
        when(device.isRoutedThroughTor()).thenReturn(false);
        when(device.isUseAnonymizationService()).thenReturn(false);

        processor = new UpstreamTlsForwarderProcessor(
                deviceService,
                baseURLs,
                patternBlockerUtils,
                "controlbar.eblocker.org"
        );
        processor.setForwarderUrl("http://127.0.0.1:" + serverPort + "/");
    }

    @AfterEach
    public void tearDown() {
        releaseServerResponse.countDown();
        if (processor != null) {
            processor.shutdown();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    private void holdServerResponse() {
        try {
            releaseServerResponse.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private IcapTransaction newReqmodTransaction(HttpMethod method, String url, byte[] body, boolean withPreview) {
        DefaultIcapRequest icapReq = new DefaultIcapRequest(IcapVersion.ICAP_1_0, IcapMethod.REQMOD, "icap://127.0.0.1:1344/request", "");
        if (withPreview) {
            icapReq.addHeader(IcapHeaders.Names.PREVIEW, "0");
        }
        FullHttpRequest httpReq = new DefaultFullHttpRequest(
                HttpVersion.HTTP_1_1,
                method,
                url,
                body != null ? Unpooled.wrappedBuffer(body) : Unpooled.EMPTY_BUFFER
        );
        icapReq.setHttpRequest(httpReq);
        IcapTransaction tx = new IcapTransaction(icapReq);
        tx.setSession(session);
        return tx;
    }

    @Test
    public void forwardsHttpsGetScrubsInternalHeadersAndClearsPreview() {
        AtomicReference<String> seenForwardUrl = new AtomicReference<>();
        AtomicReference<String> seenAcceptEncoding = new AtomicReference<>();
        AtomicReference<String> seenSessionHeader = new AtomicReference<>();
        AtomicReference<String> seenDeviceHeader = new AtomicReference<>();

        server.createContext("/", exchange -> {
            seenForwardUrl.set(exchange.getRequestHeaders().getFirst(UpstreamTlsForwarderProcessor.FORWARD_URL_HEADER));
            seenAcceptEncoding.set(exchange.getRequestHeaders().getFirst("Accept-Encoding"));
            seenSessionHeader.set(exchange.getRequestHeaders().getFirst("X-eblocker-session-id"));
            seenDeviceHeader.set(exchange.getRequestHeaders().getFirst(UpstreamTlsForwarderProcessor.DEVICE_ID_HEADER));
            byte[] respBytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, respBytes.length);
            exchange.getResponseBody().write(respBytes);
            exchange.close();
        });

        IcapTransaction tx = newReqmodTransaction(HttpMethod.GET, "https://www.miruro-test.example/api/v1/schedule/newest", null, true);
        tx.getRequest().headers().set(HttpHeaders.Names.ACCEPT_ENCODING, "gzip, deflate, br, zstd");
        tx.getRequest().headers().set("X-eblocker-session-id", "abc123");
        tx.getRequest().headers().set("X-eBlocker-Device-Id", "spoofed-device");
        tx.getRequest().headers().set("Via", "1.1 eblocker");

        boolean cont = processor.process(tx);

        Assertions.assertFalse(cont, "Expected processor to handle response transition");
        Assertions.assertTrue(tx.isResponse(), "Transaction should transition to response");
        Assertions.assertFalse(tx.isComplete(), "Expected complete=false so RESPMOD pipeline executes");
        Assertions.assertFalse(tx.isPreview(), "Expected Preview cleared once upstream response arrived");
        Assertions.assertEquals(200, tx.getResponse().getStatus().code());
        Assertions.assertEquals("{\"ok\":true}", tx.getResponse().content().toString(StandardCharsets.UTF_8));
        Assertions.assertEquals("https://www.miruro-test.example/api/v1/schedule/newest", seenForwardUrl.get());
        Assertions.assertEquals("gzip, deflate, br", seenAcceptEncoding.get());
        Assertions.assertNull(seenSessionHeader.get());
        Assertions.assertEquals("dev1", seenDeviceHeader.get(),
                "local forwarder must receive the session device id, never a client-spoofed header");
        verify(patternBlockerUtils).countPassedDomain(session, tx);
    }

    @Test
    public void requestsContinueForPostPreviewWithDeclaredBody() {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            exchange.sendResponseHeaders(200, 0);
            exchange.close();
        });

        IcapTransaction tx = newReqmodTransaction(HttpMethod.POST, "https://www.miruro-test.example/api/submit", null, true);
        tx.getRequest().headers().set(HttpHeaders.Names.CONTENT_LENGTH, "12");
        tx.setComplete(true); // simulate earlier request processor setting complete

        boolean cont = processor.process(tx);

        Assertions.assertFalse(cont);
        Assertions.assertTrue(tx.isRequest());
        Assertions.assertTrue(tx.isPreview());
        Assertions.assertFalse(tx.isComplete(), "Expected complete=false to trigger ICAP 100 Continue");
        Assertions.assertEquals(0, hits.get());
    }

    @Test
    public void forwardsPostBodyAndMarksHeadComplete() {
        AtomicReference<String> seenMethod = new AtomicReference<>();
        AtomicReference<String> seenBody = new AtomicReference<>();
        server.createContext("/", exchange -> {
            seenMethod.set(exchange.getRequestMethod());
            seenBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = "accepted".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(201, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });

        IcapTransaction postTx = newReqmodTransaction(
                HttpMethod.POST,
                "https://www.miruro-test.example/api/submit",
                "{\"x\":42}".getBytes(StandardCharsets.UTF_8),
                false
        );
        Assertions.assertFalse(processor.process(postTx));
        Assertions.assertEquals("POST", seenMethod.get());
        Assertions.assertEquals("{\"x\":42}", seenBody.get());
        Assertions.assertEquals(201, postTx.getResponse().getStatus().code());

        IcapTransaction headTx = newReqmodTransaction(HttpMethod.HEAD, "https://www.miruro-test.example/ping", null, false);
        Assertions.assertFalse(processor.process(headTx));
        Assertions.assertTrue(headTx.isComplete(), "HEAD should skip RESPMOD body pipeline");
    }

    @Test
    public void bypassesIneligibleRequestsAndFallsBackOnProxyError() {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            exchange.getResponseHeaders().add(UpstreamTlsForwarderProcessor.PROXY_ERROR_HEADER, "1");
            exchange.sendResponseHeaders(502, 0);
            exchange.close();
        });

        // Plain HTTP -> bypass
        Assertions.assertTrue(processor.process(newReqmodTransaction(HttpMethod.GET, "http://example.com/", null, false)));
        // Local/RFC1918 -> bypass
        Assertions.assertTrue(processor.process(newReqmodTransaction(HttpMethod.GET, "https://10.0.2.2/status", null, false)));
        // Control bar -> bypass
        Assertions.assertTrue(processor.process(newReqmodTransaction(HttpMethod.GET, "https://controlbar.eblocker.org/", null, false)));
        // Cert test port -> bypass
        Assertions.assertTrue(processor.process(newReqmodTransaction(HttpMethod.GET, "https://example.com:3001/", null, false)));
        // WebSocket upgrade -> bypass
        IcapTransaction wsTx = newReqmodTransaction(HttpMethod.GET, "https://example.com/ws", null, false);
        wsTx.getRequest().headers().set(HttpHeaders.Names.UPGRADE, "websocket");
        Assertions.assertTrue(processor.process(wsTx));
        // HTTP/3 extended CONNECT (WebSocket/WebTransport): tunnel must not use
        // the bounded TLS forwarder and must be left to the QUIC proxy.
        IcapTransaction connectTx = newReqmodTransaction(HttpMethod.CONNECT, "https://example.com/ws", null, false);
        Assertions.assertTrue(processor.process(connectTx));
        // Tor device -> bypass
        when(device.isRoutedThroughTor()).thenReturn(true);
        Assertions.assertTrue(processor.process(newReqmodTransaction(HttpMethod.GET, "https://example.com/", null, false)));
        when(device.isRoutedThroughTor()).thenReturn(false);
        // VPN / anonymized device -> bypass
        when(device.isUseAnonymizationService()).thenReturn(true);
        Assertions.assertTrue(processor.process(newReqmodTransaction(HttpMethod.GET, "https://example.com/", null, false)));
        when(device.isUseAnonymizationService()).thenReturn(false);
        Assertions.assertEquals(0, hits.get());

        // Upstream proxy error marker -> graceful fallback (returns true as un-transitioned request)
        IcapTransaction errTx = newReqmodTransaction(HttpMethod.GET, "https://www.miruro-test.example/fail", null, false);
        Assertions.assertTrue(processor.process(errTx));
        Assertions.assertTrue(errTx.isRequest());
        Assertions.assertEquals(1, hits.get());
    }

    @Test
    public void disabledProcessorBypassesRequests() {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            exchange.sendResponseHeaders(200, 0);
            exchange.close();
        });
        processor.setEnabled(false);

        IcapTransaction tx = newReqmodTransaction(HttpMethod.GET, "https://www.miruro-test.example/", null, false);

        Assertions.assertTrue(processor.process(tx), "disabled processor must leave request to Squid");
        Assertions.assertTrue(tx.isRequest());
        Assertions.assertEquals(0, hits.get());
    }

    @Test
    public void oversizedResponseFallsBackToSquid() {
        server.createContext("/", exchange -> {
            byte[] respBytes = "too-large".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, respBytes.length);
            exchange.getResponseBody().write(respBytes);
            exchange.close();
        });
        processor.setMaxBodyBytes(4);

        IcapTransaction tx = newReqmodTransaction(HttpMethod.GET, "https://www.miruro-test.example/large", null, false);

        Assertions.assertTrue(processor.process(tx), "oversized response must fall back to Squid");
        Assertions.assertTrue(tx.isRequest());
    }

    @Test
    public void stalledResponseBodyTimesOutAndFallsBackToSquid() {
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write("{\"partial\":".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            holdServerResponse();
            exchange.close();
        });
        processor.setBodyTimeout(Duration.ofMillis(300));

        IcapTransaction tx = newReqmodTransaction(HttpMethod.GET, "https://www.miruro-test.example/stalled", null, false);
        long start = System.nanoTime();
        boolean cont = processor.process(tx);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        Assertions.assertTrue(cont, "stalled response body must fall back to Squid");
        Assertions.assertTrue(tx.isRequest());
        Assertions.assertTrue(elapsedMs < 2000, "process() took " + elapsedMs + "ms; body timeout was not enforced");
    }

    @Test
    public void streamingContentTypeFallsBackImmediatelyWithoutReadingBody() {
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write("data: hello\n\n".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            holdServerResponse();
            exchange.close();
        });
        processor.setBodyTimeout(Duration.ofSeconds(5));

        IcapTransaction tx = newReqmodTransaction(HttpMethod.GET, "https://www.miruro-test.example/events", null, false);
        long start = System.nanoTime();
        boolean cont = processor.process(tx);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        Assertions.assertTrue(cont, "streaming content type must fall back to Squid");
        Assertions.assertTrue(tx.isRequest());
        Assertions.assertTrue(elapsedMs < 1500, "streaming response waited " + elapsedMs + "ms before falling back");
    }

    @Test
    public void chunkedResponseExceedingMaxBodyBytesFallsBackToSquid() {
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/octet-stream");
            exchange.sendResponseHeaders(200, 0);
            byte[] respBytes = new byte[64];
            exchange.getResponseBody().write(respBytes);
            exchange.getResponseBody().flush();
            holdServerResponse();
            exchange.close();
        });
        processor.setMaxBodyBytes(16);
        processor.setBodyTimeout(Duration.ofSeconds(5));

        IcapTransaction tx = newReqmodTransaction(HttpMethod.GET, "https://www.miruro-test.example/chunked-large", null, false);
        long start = System.nanoTime();
        boolean cont = processor.process(tx);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        Assertions.assertTrue(cont, "chunked oversized response must fall back to Squid");
        Assertions.assertTrue(tx.isRequest());
        Assertions.assertTrue(elapsedMs < 2000, "oversized chunked response waited " + elapsedMs + "ms");
    }

    @Test
    public void chunkedResponseWithinLimitIsForwarded() {
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/plain");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write("chunked-ok".getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });

        IcapTransaction tx = newReqmodTransaction(HttpMethod.GET, "https://www.miruro-test.example/chunked-ok", null, false);

        Assertions.assertFalse(processor.process(tx));
        Assertions.assertTrue(tx.isResponse());
        Assertions.assertEquals("chunked-ok", tx.getResponse().content().toString(StandardCharsets.UTF_8));
    }
}
