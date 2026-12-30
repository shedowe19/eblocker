package org.eblocker.server.common.developer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DeveloperActivationClientTest {

    private static final String KEY = "ABCD2345";
    private static final String DEVICE_ID = "11111111-2222-3333-4444-555555555555";
    private static final String DEVICE_NAME = "My eBlocker";
    private static final String APP_VERSION = "4.6.10";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DeveloperActivationClient client = new DeveloperActivationClient(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .version(HttpClient.Version.HTTP_1_1)
            .build(), true);

    private HttpServer server;
    private volatile String recordedMethod;
    private volatile String recordedPath;
    private volatile String recordedContentType;
    private volatile String recordedBody;

    @AfterEach
    void tearDown() {
        stopServer();
    }

    private void stopServer() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private String startServer(int status, String responseBody) throws IOException {
        stopServer();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            recordedMethod = exchange.getRequestMethod();
            recordedPath = exchange.getRequestURI().getPath();
            recordedContentType = exchange.getRequestHeaders().getFirst("Content-Type");
            recordedBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            if (bytes.length == 0) {
                exchange.sendResponseHeaders(status, -1);
            } else {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(bytes);
                }
            }
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void activateReturnsTokenAndSendsExpectedRequest() throws Exception {
        String baseUrl = startServer(200, "{\"token\":\"eb1.x.y\"}");

        String token = client.activate(baseUrl + "/license/", KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION);

        assertEquals("eb1.x.y", token);
        assertEquals("POST", recordedMethod);
        assertEquals("/license/api/v1/developer/activate", recordedPath);
        assertNotNull(recordedContentType);
        assertTrue(recordedContentType.startsWith("application/json"));

        JsonNode request = objectMapper.readTree(recordedBody);
        assertEquals(4, request.size());
        assertEquals(KEY, request.get("key").asText());
        assertEquals(DEVICE_ID, request.get("deviceId").asText());
        assertEquals(DEVICE_NAME, request.get("deviceName").asText());
        assertEquals(APP_VERSION, request.get("appVersion").asText());

        client.activate(baseUrl + "/license", KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION);
        assertEquals("/license/api/v1/developer/activate", recordedPath);
        assertFalse(recordedPath.contains("//"));
    }

    @Test
    void mapsInvalidKeyResponse() throws Exception {
        assertActivationError(DeveloperActivationError.INVALID_KEY, 400, "{\"error\":\"invalid_key\"}");
        assertActivationError(DeveloperActivationError.INVALID_KEY, 400, "{\"error\":\"rate_limited\"}");
    }

    @Test
    void mapsRateLimitedResponse() throws Exception {
        assertActivationError(DeveloperActivationError.RATE_LIMITED, 429, "{\"error\":\"rate_limited\"}");
        assertActivationError(DeveloperActivationError.RATE_LIMITED, 429, "{\"error\":\"invalid_key\"}");
    }

    @Test
    void mapsServerErrorResponses() throws Exception {
        assertActivationError(DeveloperActivationError.SERVER_ERROR, 500, "boom");
        assertActivationError(DeveloperActivationError.SERVER_ERROR, 500, "{\"error\":\"invalid_key\"}");
        assertActivationError(DeveloperActivationError.SERVER_ERROR, 503, "{\"error\":\"internal_error\"}");
        assertActivationError(DeveloperActivationError.SERVER_ERROR, 503, "{\"error\":\"invalid_key\"}");
        assertActivationError(DeveloperActivationError.SERVER_ERROR, 401, "{\"error\":\"rate_limited\"}");
        assertActivationError(DeveloperActivationError.SERVER_ERROR, 403, "{\"error\":\"invalid_key\"}");
        assertActivationError(DeveloperActivationError.SERVER_ERROR, 404, "{\"error\":\"not_found\"}");
        assertActivationError(DeveloperActivationError.SERVER_ERROR, 302, "{\"error\":\"invalid_key\"}");
    }

    @Test
    void mapsInvalidResponsesOnlyForStatus200() throws Exception {
        assertActivationError(DeveloperActivationError.INVALID_RESPONSE, 200, "not-json");
        assertActivationError(DeveloperActivationError.INVALID_RESPONSE, 200, "{}");
        assertActivationError(DeveloperActivationError.INVALID_RESPONSE, 200, "{\"token\":\"\"}");
        assertActivationError(DeveloperActivationError.INVALID_RESPONSE, 200, "{\"error\":\"invalid_key\"}");
    }

    @Test
    void mapsUnreachableServer() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }
        String baseUrl = "http://127.0.0.1:" + port + "/license";

        DeveloperActivationException exception = assertThrows(DeveloperActivationException.class,
                () -> client.activate(baseUrl, KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION));

        assertEquals(DeveloperActivationError.SERVER_UNREACHABLE, exception.getError());
    }

    @Test
    void productionClientRejectsPlainHttpServerUrl() throws Exception {
        String baseUrl = startServer(200, "{\"token\":\"eb1.x.y\"}");

        DeveloperActivationException exception = assertThrows(DeveloperActivationException.class,
                () -> new DeveloperActivationClient().activate(baseUrl + "/license", KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION));

        assertEquals(DeveloperActivationError.SERVER_UNREACHABLE, exception.getError());
        assertNull(recordedMethod);
        assertFalse(String.valueOf(exception.getMessage()).contains(KEY));
    }

    @Test
    void productionClientRejectsNonHttpsSchemes() throws Exception {
        DeveloperActivationException exception = assertThrows(DeveloperActivationException.class,
                () -> new DeveloperActivationClient().activate("file:///tmp/license", KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION));

        assertEquals(DeveloperActivationError.SERVER_UNREACHABLE, exception.getError());
    }

    @Test
    void activationErrorDoesNotExposeKeyOrToken() throws Exception {
        String baseUrl = startServer(400, "{\"error\":\"invalid_key\"}");

        DeveloperActivationException exception = assertThrows(DeveloperActivationException.class,
                () -> client.activate(baseUrl + "/license", KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION));

        String message = String.valueOf(exception.getMessage());
        assertFalse(message.contains(KEY));
        assertFalse(message.contains("eb1."));
    }

    private void assertActivationError(DeveloperActivationError expected, int status, String body) throws Exception {
        String baseUrl = startServer(status, body);

        DeveloperActivationException exception = assertThrows(DeveloperActivationException.class,
                () -> client.activate(baseUrl + "/license", KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION));

        assertEquals(expected, exception.getError());
    }
}
