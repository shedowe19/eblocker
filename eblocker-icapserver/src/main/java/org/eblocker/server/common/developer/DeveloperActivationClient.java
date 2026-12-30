package org.eblocker.server.common.developer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client for the license server's Developer Mode activation endpoint.
 *
 * Never logs or includes the activation key or returned token in messages.
 */
@Singleton
public class DeveloperActivationClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final String ACTIVATE_PATH = "/api/v1/developer/activate";

    private final HttpClient httpClient;
    private final boolean allowInsecureHttp;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Inject
    public DeveloperActivationClient() {
        this(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build(), false);
    }

    DeveloperActivationClient(HttpClient httpClient) {
        this(httpClient, false);
    }

    /**
     * Test-visible seam: plain HTTP is only accepted when explicitly enabled by tests.
     */
    DeveloperActivationClient(HttpClient httpClient, boolean allowInsecureHttp) {
        this.httpClient = httpClient;
        this.allowInsecureHttp = allowInsecureHttp;
    }

    public String activate(String baseUrl, String key, String deviceId, String deviceName, String appVersion) {
        URI uri;
        try {
            uri = URI.create(buildActivateUrl(baseUrl));
        } catch (IllegalArgumentException e) {
            throw new DeveloperActivationException(DeveloperActivationError.SERVER_UNREACHABLE,
                    "Invalid license server URL");
        }

        String requestJson;
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("key", key);
            body.put("deviceId", deviceId);
            body.put("deviceName", deviceName);
            body.put("appVersion", appVersion);
            requestJson = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new DeveloperActivationException(DeveloperActivationError.INVALID_RESPONSE,
                    "Could not encode activation request");
        }

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DeveloperActivationException(DeveloperActivationError.SERVER_UNREACHABLE,
                    "Activation request interrupted");
        } catch (IOException e) {
            throw new DeveloperActivationException(DeveloperActivationError.SERVER_UNREACHABLE,
                    "License server unreachable");
        }

        int status = response.statusCode();
        String responseBody = response.body();
        if (status == 200) {
            String token = parseToken(responseBody);
            if (token == null) {
                throw new DeveloperActivationException(DeveloperActivationError.INVALID_RESPONSE,
                        "Invalid activation response");
            }
            return token;
        }

        throw new DeveloperActivationException(mapError(status),
                "Activation failed with status " + status);
    }

    private String buildActivateUrl(String baseUrl) {
        if (baseUrl == null) {
            throw new IllegalArgumentException("Missing base URL");
        }
        String normalized = baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Missing base URL");
        }
        String activateUrl = normalized + ACTIVATE_PATH;
        URI uri;
        try {
            uri = URI.create(activateUrl);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid license server URL", e);
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new IllegalArgumentException("Invalid license server URL");
        }
        boolean https = "https".equalsIgnoreCase(scheme);
        boolean testHttp = allowInsecureHttp && "http".equalsIgnoreCase(scheme);
        if (!https && !testHttp) {
            throw new IllegalArgumentException("License server URL must use https");
        }
        return activateUrl;
    }

    private String parseToken(String body) {
        JsonNode root = readJson(body);
        if (root == null || !root.isObject()) {
            return null;
        }
        JsonNode tokenNode = root.get("token");
        if (tokenNode == null || !tokenNode.isTextual() || tokenNode.asText().isBlank()) {
            return null;
        }
        return tokenNode.asText();
    }

    private JsonNode readJson(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(body);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static DeveloperActivationError mapError(int status) {
        if (status == 400) {
            return DeveloperActivationError.INVALID_KEY;
        }
        if (status == 429) {
            return DeveloperActivationError.RATE_LIMITED;
        }
        return DeveloperActivationError.SERVER_ERROR;
    }
}
