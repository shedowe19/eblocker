/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.web;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.eblocker.server.common.exceptions.ServiceNotAvailableException;
import org.eblocker.server.http.controller.wrapper.ControllerWrapperFactory;
import org.eblocker.server.http.server.CacheControlPostProcessor;
import org.eblocker.server.http.server.ExceptionLogger;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.exception.ServiceNotAvailableServiceException;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

public class WebServerTest {
    private WebServer server;
    private WebServer.BoundConnector httpConnector;
    private int httpPort;
    private final List<FinallyRecord> finallyRecords = new CopyOnWriteArrayList<>();
    private static volatile CountDownLatch slowRequestStarted = new CountDownLatch(1);
    private static volatile CountDownLatch slowRequestRelease = new CountDownLatch(1);

    @BeforeEach
    public void setUp() throws Exception {
        slowRequestStarted = new CountDownLatch(1);
        slowRequestRelease = new CountDownLatch(1);
        JsonHttpSerializer serializer = JsonHttpSerializer.standard();
        TestController controller = new TestController();
        ProxiedController proxiedController = ControllerWrapperFactory.wrap(ProxiedController.class);

        server = new WebServer(serializer)
                .addPreprocessor(request -> {
                    request.putAttachment("trace", "preprocessed");
                    if ("true".equals(request.getHeader("X-Deny"))) {
                        throw new UnauthorizedException("denied");
                    }
                })
                .addPostprocessor(new CacheControlPostProcessor())
                .addPostprocessor((request, response) -> response.addHeader("X-Post", "applied"))
                .addFinallyProcessor(new ExceptionLogger())
                .addFinallyProcessor((request, response) -> finallyRecords.add(new FinallyRecord(
                        request.getHttpMethod().name(), request.getPath(),
                        response.getResponseStatus().code(),
                        response.hasException() ? response.getException() : null)))
                .setMaxContentSize(1024)
                .noCompression()
                .mapException(ServiceNotAvailableException.class, ServiceNotAvailableServiceException.class);

        server.uri("/api/items/{id}", controller).action("getItem", io.netty.handler.codec.http.HttpMethod.GET)
                .name("test.item.get");
        server.uri("/api/device/{deviceId}", controller).action("device", io.netty.handler.codec.http.HttpMethod.GET)
                .name("test.device.get");
        server.uri("/api/echo", controller).action("echo", io.netty.handler.codec.http.HttpMethod.POST)
                .name("test.echo");
        server.uri("/api/slow", controller).action("slow", io.netty.handler.codec.http.HttpMethod.GET)
                .name("test.slow");
        server.uri("/raw/bytes", controller).action("rawBytes", io.netty.handler.codec.http.HttpMethod.GET)
                .noSerialization().name("test.raw.bytes");
        server.uri("/raw/string", controller).action("rawString", io.netty.handler.codec.http.HttpMethod.GET)
                .noSerialization().name("test.raw.string");
        server.uri("/api/error/notfound", controller).action("notFound", io.netty.handler.codec.http.HttpMethod.GET);
        server.uri("/api/error/unauthorized", controller).action("unauthorized", io.netty.handler.codec.http.HttpMethod.GET);
        server.uri("/api/error/unexpected", controller).action("unexpected", io.netty.handler.codec.http.HttpMethod.GET);
        server.uri("/api/error/service", controller).action("serviceUnavailable", io.netty.handler.codec.http.HttpMethod.GET);
        server.uri("/api/error/checked", controller).action("checkedFailure", io.netty.handler.codec.http.HttpMethod.GET);
        server.uri("/api/proxy", proxiedController).action("proxied", io.netty.handler.codec.http.HttpMethod.GET);
        server.regex("/.*", controller).method(io.netty.handler.codec.http.HttpMethod.GET)
                .name("static.route").noSerialization();

        httpConnector = server.bind(0);
        httpPort = httpConnector.getLocalPort();
        assertTrue(httpPort > 0);
    }

    @AfterEach
    public void tearDown() throws Exception {
        if (httpConnector != null) {
            httpConnector.close();
        }
        if (server != null) {
            server.shutdown();
        }
    }

    @Test
    public void jsonResponseWithParametersHeadersAndPostprocessor() throws Exception {
        HttpResult result = send("GET", "/api/items/42?id=query&query=hello+world",
                null, Map.of("id", "header", "X-Test", "value"));
        assertEquals(200, result.status);
        assertEquals("application/json; charset=UTF-8", result.header("content-type"));
        assertEquals("no-cache, no-store, must-revalidate", result.header("cache-control"));
        assertEquals("applied", result.header("x-post"));
        String body = result.bodyText();
        assertTrue(body.contains("\"id\":\"42\""), body);
        assertTrue(body.contains("\"query\":\"hello world\""), body);
        assertTrue(body.contains("\"header\":\"value\""), body);
        assertTrue(body.contains("\"trace\":\"preprocessed\""), body);
        assertTrue(body.contains("\"date\":\"1973-11-29T21:33:09.000Z\""), body);
        assertTrue(body.contains("\"text\":\"a&b\""), body);
        assertFalse(body.contains("nullField"), body);

        assertEquals(1, finallyRecords.size());
        assertEquals(200, finallyRecords.get(0).status);
        assertNull(finallyRecords.get(0).exception);
        assertEquals("GET", finallyRecords.get(0).method);
    }

    @Test
    public void pathParameterOverridesQueryAndHeader() throws Exception {
        HttpResult result = send("GET", "/api/device/my-device?deviceId=from-query", null,
                Map.of("deviceId", "from-header"));
        assertEquals(200, result.status);
        assertTrue(result.bodyText().contains("\"deviceId\":\"my-device\""), result.bodyText());

        result = send("GET", "/api/device/my%20device", null, Map.of("deviceId", "from-header"));
        assertEquals(200, result.status);
        assertTrue(result.bodyText().contains("\"deviceId\":\"my device\""), result.bodyText());
    }

    @Test
    public void postJsonBodyIsDeserializedAndSerialized() throws Exception {
        HttpResult result = send("POST", "/api/echo", "{\"name\":\"hello&world\",\"count\":21}",
                Map.of("Content-Type", "application/json"));
        assertEquals(200, result.status);
        assertEquals("application/json; charset=UTF-8", result.header("content-type"));
        String body = result.bodyText();
        assertTrue(body.contains("\"name\":\"hello&world\""), body);
        assertTrue(body.contains("\"count\":21"), body);
        assertTrue(body.contains("\"doubled\":42"), body);
    }

    @Test
    public void rawResponsesAreNotJsonSerialized() throws Exception {
        HttpResult bytes = send("GET", "/raw/bytes", null, Map.of());
        assertEquals(200, bytes.status);
        assertEquals("application/octet-stream", bytes.header("content-type"));
        assertArrayEquals(new byte[]{1, 2, 3, 4}, bytes.body);

        HttpResult string = send("GET", "/raw/string", null, Map.of());
        assertEquals(200, string.status);
        assertEquals("application/csv", string.header("content-type"));
        assertEquals("a,b,c", string.bodyText());

        HttpResult staticFile = send("GET", "/static/file.css?version=1", null, Map.of());
        assertEquals(200, staticFile.status);
        assertEquals("text/css", staticFile.header("content-type"));
        assertEquals("/static/file.css?version=1", staticFile.bodyText());
    }

    @Test
    public void errorExceptionsAreMappedToStatusAndJsonMessage() throws Exception {
        assertError("GET", "/api/error/notfound", null, Map.of(), 404, "\"not-here\"");
        assertError("GET", "/api/error/unauthorized", null, Map.of(), 401, "\"error.token.invalid\"");
        assertError("GET", "/api/error/unexpected", null, Map.of(), 500, "\"boom\"");
        assertError("GET", "/api/error/checked", null, Map.of(), 500, "\"checked failure\"");
        assertError("GET", "/api/error/service", null, Map.of(), 503, "\"not ready\"");
        assertError("GET", "/api/proxy", null, Map.of(), 503, "\"Controller method proxied not yet available\"");

        HttpResult denied = send("GET", "/api/items/1", null, Map.of("X-Deny", "true"));
        assertEquals(401, denied.status);
        assertEquals("\"denied\"", denied.bodyText());
        assertTrue(finallyRecords.stream().anyMatch(r -> r.status == 401
                && r.exception instanceof UnauthorizedException));
        assertTrue(finallyRecords.stream().anyMatch(r -> r.status == 503
                && r.exception instanceof ServiceNotAvailableServiceException));
        assertTrue(finallyRecords.stream().anyMatch(r -> r.status == 500
                && r.exception instanceof IllegalStateException));
    }

    @Test
    public void methodNotAllowedIncludesAllowHeader() throws Exception {
        HttpResult result = send("DELETE", "/api/items/42", null, Map.of());
        assertEquals(405, result.status);
        assertEquals("GET", result.header("allow"));
        String body = result.bodyText();
        assertTrue(body.startsWith("\"http://"), body);
        assertTrue(body.endsWith("/api/items/42\""), body);
        assertTrue(result.header("content-type").startsWith("application/json"));
    }

    @Test
    public void formatAndAcceptNegotiation() throws Exception {
        HttpResult formatJson = send("GET", "/api/items/1?format=json", null, Map.of());
        assertEquals(200, formatJson.status);

        HttpResult badFormat = send("GET", "/api/items/1?format=xml", null, Map.of());
        assertEquals(400, badFormat.status);
        assertEquals("\"Requested representation format not supported: xml. Supported formats: json\"",
                badFormat.bodyText());

        HttpResult notAcceptable = send("GET", "/api/items/1", null, Map.of("Accept", "text/plain"));
        assertEquals(406, notAcceptable.status);
        assertTrue(notAcceptable.bodyText().contains("Supported Media Types:"), notAcceptable.bodyText());

        HttpResult wildcard = send("GET", "/api/items/1", null, Map.of("Accept", "*/*"));
        assertEquals(200, wildcard.status);
    }

    @Test
    public void contentLargerThanMaxIsRejected() throws Exception {
        String large = "{\"name\":\"" + "x".repeat(2000) + "\"}";
        try {
            HttpResult result = send("POST", "/api/echo", large, Map.of("Content-Type", "application/json"));
            assertEquals(413, result.status);
        } catch (IOException e) {
            // The connection may be closed immediately by Jetty for an unconsumed oversized body.
        }
    }

    @Test
    public void defaultMaxContentSizeAllowsSettingsBackupsUpToOneMegabyte() throws Exception {
        WebServer uploadServer = new WebServer(JsonHttpSerializer.standard()).noCompression();
        uploadServer.uri("/api/echo", new TestController())
                .action("echo", io.netty.handler.codec.http.HttpMethod.POST)
                .name("test.upload.echo");
        WebServer.BoundConnector connector = uploadServer.bind(0);
        try {
            int port = connector.getLocalPort();
            String backup26Kb = jsonBodyOfSize(26 * 1024);
            HttpResult small = sendTo(port, "http", "POST", "/api/echo", backup26Kb,
                    Map.of("Content-Type", "application/json"));
            assertEquals(200, small.status);

            String backup1Mb = jsonBodyOfSize(1024 * 1024);
            HttpResult boundary = sendTo(port, "http", "POST", "/api/echo", backup1Mb,
                    Map.of("Content-Type", "application/json"));
            assertEquals(200, boundary.status);

            String tooLarge = jsonBodyOfSize(1024 * 1024 + 1);
            try {
                HttpResult rejected = sendTo(port, "http", "POST", "/api/echo", tooLarge,
                        Map.of("Content-Type", "application/json"));
                assertEquals(413, rejected.status);
            } catch (IOException e) {
                // An oversized request may be rejected while the client is still sending the body.
            }
        } finally {
            connector.close();
            uploadServer.shutdown();
        }
    }

    private static String jsonBodyOfSize(int totalBytes) {
        String prefix = "{\"name\":\"";
        String suffix = "\"}";
        return prefix + "x".repeat(totalBytes - prefix.length() - suffix.length()) + suffix;
    }

    @Test
    public void unresolvableUrlWithoutCatchAllReturns404() throws Exception {
        WebServer smallServer = new WebServer();
        smallServer.uri("/known", new SimpleController())
                .method(io.netty.handler.codec.http.HttpMethod.GET);
        WebServer.BoundConnector connector = smallServer.bind(0);
        try {
            HttpResult result = sendTo(connector.getLocalPort(), "http", "GET", "/unknown", null, Map.of());
            assertEquals(404, result.status);
            assertTrue(result.bodyText().contains("Unresolvable URL: http://"), result.bodyText());
        } finally {
            connector.close();
            smallServer.shutdown();
        }
    }

    @Test
    public void securityHeadersOnApiAndErrorResponses() throws Exception {
        HttpResult result = send("GET", "/api/items/42", null, Map.of());
        assertEquals(200, result.status);
        assertBaseSecurityHeaders(result);
        assertNull(result.header("strict-transport-security"));

        HttpResult error = send("GET", "/api/error/notfound", null, Map.of());
        assertEquals(404, error.status);
        assertBaseSecurityHeaders(error);
        assertNull(error.header("strict-transport-security"));

        HttpResult staticResponse = send("GET", "/static/file.css?version=1", null, Map.of());
        assertEquals(200, staticResponse.status);
        assertBaseSecurityHeaders(staticResponse);
    }

    private static void assertBaseSecurityHeaders(HttpResult result) {
        assertEquals("nosniff", result.header("x-content-type-options"));
        assertEquals("same-origin", result.header("referrer-policy"));
        assertEquals("geolocation=(), camera=(), microphone=(), payment=(), usb=()",
                result.header("permissions-policy"));
    }

    @Test
    public void httpsContextUpdateKeepsInFlightRequestAndAppliesNewCertificate() throws Exception {
        int httpsPort = freePort();
        SSLContext firstContext = serverSslContext("test-data/unit-test-https-localhost.jks");
        SSLContext secondContext = serverSslContext("test-data/unit-test-alternative-ca.jks");
        server.setSSLContext(firstContext);
        WebServer.BoundConnector https = server.bind(httpsPort);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            X509Certificate before = fetchServerCertificate(httpsPort);
            Future<HttpResult> pending = executor.submit(
                    () -> sendTo(httpsPort, "https", "GET", "/api/slow", null, Map.of()));
            assertTrue(slowRequestStarted.await(5, TimeUnit.SECONDS),
                    "slow request did not reach the handler");
            https.updateSslContext(secondContext);
            assertTrue(https.isOpen());
            slowRequestRelease.countDown();
            HttpResult result = pending.get(10, TimeUnit.SECONDS);
            assertEquals(200, result.status);
            assertTrue(result.bodyText().contains("\"slow\":\"done\""), result.bodyText());

            X509Certificate after = fetchServerCertificate(httpsPort);
            assertFalse(Arrays.equals(before.getEncoded(), after.getEncoded()),
                    "new TLS connections must use the updated SSLContext");
        } finally {
            slowRequestRelease.countDown();
            executor.shutdownNow();
            https.close();
        }
    }

    @Test
    public void httpsConnectorCanBeAddedReboundAndRemovedWithoutAffectingHttp() throws Exception {
        int httpsPort = freePort();
        server.setSSLContext(serverSslContext());
        WebServer.BoundConnector https = server.bind(httpsPort);
        try {
            HttpResult httpsResult = sendTo(httpsPort, "https", "GET", "/api/items/7", null, Map.of());
            assertEquals(200, httpsResult.status);
            assertTrue(httpsResult.bodyText().contains("\"id\":\"7\""), httpsResult.bodyText());
            assertBaseSecurityHeaders(httpsResult);
            assertEquals("max-age=31536000", httpsResult.header("strict-transport-security"));

            HttpResult httpResult = send("GET", "/api/items/8", null, Map.of());
            assertEquals(200, httpResult.status);
            assertBaseSecurityHeaders(httpResult);
            assertNull(httpResult.header("strict-transport-security"));

            https.close();
            assertConnectionRefused(httpsPort);
            assertEquals(200, send("GET", "/api/items/9", null, Map.of()).status);

            server.setSSLContext(serverSslContext());
            WebServer.BoundConnector rebound = server.bind(httpsPort);
            try {
                HttpResult reboundResult = sendTo(httpsPort, "https", "GET", "/api/items/10", null, Map.of());
                assertEquals(200, reboundResult.status);
                assertTrue(reboundResult.bodyText().contains("\"id\":\"10\""), reboundResult.bodyText());
                assertEquals(200, send("GET", "/api/items/11", null, Map.of()).status);
            } finally {
                rebound.close();
            }
            assertConnectionRefused(httpsPort);
        } finally {
            https.close();
        }
    }

    private void assertError(String method, String path, String body, Map<String, String> headers,
                             int expectedStatus, String expectedBody) throws Exception {
        HttpResult result = send(method, path, body, headers);
        assertEquals(expectedStatus, result.status, method + " " + path + " body=" + result.bodyText());
        assertEquals(expectedBody, result.bodyText());
        assertTrue(result.header("content-type").startsWith("application/json"));
    }

    private HttpResult send(String method, String path, String body, Map<String, String> headers) throws Exception {
        return sendTo(httpPort, "http", method, path, body, headers);
    }

    private static HttpResult sendTo(int port, String scheme, String method, String path, String body,
                                     Map<String, String> headers) throws Exception {
        URI uri = URI.create(scheme + "://127.0.0.1:" + port + path);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10));
        if (body != null) {
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        headers.forEach(builder::header);
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .sslContext(trustAllClientContext())
                .build();
        HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        return new HttpResult(response.statusCode(), response.headers().map(), response.body());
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
        return serverSslContext("test-data/unit-test-https-localhost.jks");
    }

    private static SSLContext serverSslContext(String keystoreResource) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("JKS");
        try (InputStream in = WebServerTest.class.getClassLoader()
                .getResourceAsStream(keystoreResource)) {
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

    private static X509Certificate fetchServerCertificate(int port) throws Exception {
        SSLContext clientContext = trustAllClientContext();
        try (javax.net.ssl.SSLSocket socket = (javax.net.ssl.SSLSocket) clientContext.getSocketFactory()
                .createSocket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            socket.startHandshake();
            return (X509Certificate) socket.getSession().getPeerCertificates()[0];
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static void assertConnectionRefused(int port) {
        // Connector shutdown in Jetty can complete asynchronously under load;
        // wait briefly for the listening socket to be released.
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (true) {
            try (Socket socket = new Socket("127.0.0.1", port)) {
                if (System.nanoTime() >= deadline) {
                    fail("expected connection to port " + port + " to be refused");
                }
            } catch (IOException expected) {
                return;
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for port " + port + " to close");
            }
        }
    }

    private static final class FinallyRecord {
        private final String method;
        private final String path;
        private final int status;
        private final Throwable exception;

        private FinallyRecord(String method, String path, int status, Throwable exception) {
            this.method = method;
            this.path = path;
            this.status = status;
            this.exception = exception;
        }
    }

    private static final class HttpResult {
        private final int status;
        private final Map<String, List<String>> headers;
        private final byte[] body;

        private HttpResult(int status, Map<String, List<String>> headers, byte[] body) {
            this.status = status;
            this.headers = headers;
            this.body = body;
        }

        private String header(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(name) && !entry.getValue().isEmpty()) {
                    return entry.getValue().get(0);
                }
            }
            return null;
        }

        private String bodyText() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    public static class SimpleController {
        public Object read(Request request, Response response) {
            return "ok";
        }
    }

    public interface ProxiedController {
        Object proxied(Request request, Response response);
    }

    public static class EchoBody {
        public String name;
        public int count;
    }

    public static class TestController {
        public Object getItem(Request request, Response response) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("id", request.getHeader("id"));
            result.put("query", request.getHeader("query"));
            result.put("header", request.getHeader("X-Test"));
            result.put("trace", request.getAttachment("trace"));
            result.put("date", new Date(123456789000L));
            result.put("text", "a&b");
            result.put("nullField", null);
            return result;
        }

        public Object device(Request request, Response response) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("deviceId", request.getHeader("deviceId"));
            return result;
        }

        public Object slow(Request request, Response response) throws InterruptedException {
            slowRequestStarted.countDown();
            slowRequestRelease.await(5, TimeUnit.SECONDS);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("slow", "done");
            return result;
        }

        public Object echo(Request request, Response response) {
            EchoBody body = request.getBodyAs(EchoBody.class);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("name", body.name);
            result.put("count", body.count);
            result.put("doubled", body.count * 2);
            return result;
        }

        public Object rawBytes(Request request, Response response) {
            response.setContentType("application/octet-stream");
            ByteBuf buffer = Unpooled.wrappedBuffer(new byte[]{1, 2, 3, 4});
            return buffer;
        }

        public Object rawString(Request request, Response response) {
            response.setContentType("application/csv");
            return "a,b,c";
        }

        public Object notFound(Request request, Response response) {
            throw new NotFoundException("not-here");
        }

        public Object unauthorized(Request request, Response response) {
            throw new UnauthorizedException("error.token.invalid");
        }

        public Object unexpected(Request request, Response response) {
            throw new IllegalStateException("boom");
        }

        public Object serviceUnavailable(Request request, Response response) {
            throw new ServiceNotAvailableException("not ready");
        }

        public Object checkedFailure(Request request, Response response) throws IOException {
            throw new IOException("checked failure");
        }

        public Object read(Request request, Response response) {
            response.setContentType("text/css");
            if (request.getPath().startsWith("/static/")) {
                return request.getPath();
            }
            return "static:" + request.getPath();
        }
    }
}
