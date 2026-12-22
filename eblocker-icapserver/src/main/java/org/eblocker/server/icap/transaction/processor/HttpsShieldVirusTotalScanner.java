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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.icap.transaction.processor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Optional VirusTotal API v3 hash lookup for download protection.
 * <p>
 * Only the SHA-256 hash of already buffered candidate content is sent to
 * {@code GET https://www.virustotal.com/api/v3/files/{sha256}} with the
 * {@code x-apikey} header. Files are never uploaded; an unknown hash (HTTP 404)
 * returns {@link ScanResult#UNAVAILABLE}. All authentication, quota, HTTP,
 * timeout and parsing failures fail open as UNAVAILABLE so downloads are not
 * blocked when VirusTotal cannot be reached.
 * <p>
 * API key resolution order: system property
 * {@code eblocker.httpsShield.virustotal.apiKey}, environment variable
 * {@code EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_API_KEY}, then the key file from
 * property {@code eblocker.httpsShield.virustotal.keyFile}, environment
 * variable {@code EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_KEY_FILE} or the default
 * {@code /opt/eblocker-icap/keys/virustotal.key} (trimmed; missing or empty
 * disables the scanner). The key is never logged.
 */
@Singleton
public class HttpsShieldVirusTotalScanner implements HttpsShieldMalwareScanner {

    private static final Logger log = LoggerFactory.getLogger(HttpsShieldVirusTotalScanner.class);

    static final String API_KEY_PROPERTY = "eblocker.httpsShield.virustotal.apiKey";
    static final String API_KEY_ENV = "EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_API_KEY";
    static final String KEY_FILE_PROPERTY = "eblocker.httpsShield.virustotal.keyFile";
    static final String KEY_FILE_ENV = "EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_KEY_FILE";
    static final String DEFAULT_KEY_FILE = "/opt/eblocker-icap/keys/virustotal.key";
    static final String ENDPOINT_PROPERTY = "eblocker.httpsShield.virustotal.endpoint";
    static final String ENDPOINT_ENV = "EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_ENDPOINT";
    static final String DEFAULT_ENDPOINT = "https://www.virustotal.com/api/v3/files/";
    static final String TIMEOUT_PROPERTY = "eblocker.httpsShield.virustotal.timeoutMs";
    static final String TIMEOUT_ENV = "EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_TIMEOUT_MS";
    static final long DEFAULT_TIMEOUT_MS = 4_000;
    static final String RATE_LIMIT_PROPERTY = "eblocker.httpsShield.virustotal.maxRequestsPerMinute";
    static final String RATE_LIMIT_ENV = "EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_MAX_REQUESTS_PER_MINUTE";
    static final int DEFAULT_MAX_REQUESTS_PER_MINUTE = 4;

    static final int MAX_CACHE_ENTRIES = 512;
    static final long CACHE_TTL_MS = Duration.ofHours(1).toMillis();
    static final long UNKNOWN_CACHE_TTL_MS = Duration.ofMinutes(5).toMillis();

    private static final long RATE_LIMIT_WINDOW_MS = Duration.ofMinutes(1).toMillis();
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final String apiKey;
    private final String endpoint;
    private final Duration timeout;
    private final int maxRequestsPerMinute;
    private final Clock clock;
    private final HttpTransport transport;
    private final Map<String, CacheEntry> cache = new LinkedHashMap<>(64, 0.75f, true);
    private final ArrayDeque<Long> requestTimes = new ArrayDeque<>();

    public HttpsShieldVirusTotalScanner() {
        this(resolveApiKey(System::getProperty, System::getenv),
                resolveEndpoint(System::getProperty, System::getenv),
                Duration.ofMillis(resolveTimeoutMs(System::getProperty, System::getenv)),
                resolveMaxRequestsPerMinute(System::getProperty, System::getenv),
                Clock.systemUTC(),
                null);
    }

    HttpsShieldVirusTotalScanner(String apiKey, String endpoint, Duration timeout,
                                 int maxRequestsPerMinute, Clock clock, HttpTransport transport) {
        this.apiKey = trimToNull(apiKey);
        this.endpoint = normalizeEndpoint(endpoint);
        this.timeout = timeout != null && !timeout.isZero() && !timeout.isNegative()
                ? timeout
                : Duration.ofMillis(DEFAULT_TIMEOUT_MS);
        this.maxRequestsPerMinute = Math.max(0, maxRequestsPerMinute);
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.transport = transport != null
                ? transport
                : (this.apiKey != null ? new JavaHttpTransport(this.timeout) : null);
    }

    static HttpsShieldVirusTotalScanner disabled() {
        return new HttpsShieldVirusTotalScanner(null, DEFAULT_ENDPOINT,
                Duration.ofMillis(DEFAULT_TIMEOUT_MS), DEFAULT_MAX_REQUESTS_PER_MINUTE,
                Clock.systemUTC(), null);
    }

    @Override
    public ScanResult scan(byte[] content) {
        if (content == null || apiKey == null || transport == null) {
            return ScanResult.UNAVAILABLE;
        }
        try {
            return lookupHash(sha256Hex(content));
        } catch (RuntimeException e) {
            return ScanResult.UNAVAILABLE;
        }
    }

    ScanResult lookupHash(String sha256) {
        if (apiKey == null || transport == null || sha256 == null) {
            return ScanResult.UNAVAILABLE;
        }
        String hash = sha256.trim().toLowerCase(Locale.ROOT);
        if (!isSha256Hex(hash)) {
            return ScanResult.UNAVAILABLE;
        }
        long now = clock.millis();
        ScanResult cached = cacheGet(hash, now);
        if (cached != null) {
            return cached;
        }
        if (!acquireRateLimit(now)) {
            log.debug("VirusTotal lookup skipped: rate limit reached");
            return ScanResult.UNAVAILABLE;
        }
        HttpResult response;
        try {
            URI uri = URI.create(endpoint + hash);
            response = transport.get(uri, apiKey, timeout);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.debug("VirusTotal lookup unavailable (interrupted)");
            return ScanResult.UNAVAILABLE;
        } catch (IOException | RuntimeException e) {
            log.debug("VirusTotal lookup unavailable ({})", e.getClass().getSimpleName());
            return ScanResult.UNAVAILABLE;
        }
        if (response == null) {
            log.debug("VirusTotal lookup unavailable (empty response)");
            return ScanResult.UNAVAILABLE;
        }
        if (response.status() == 200) {
            ScanResult result = parseResponse(response.body());
            if (result != ScanResult.UNAVAILABLE) {
                cachePut(hash, result, now + CACHE_TTL_MS);
            } else {
                log.debug("VirusTotal lookup unavailable (invalid response)");
            }
            return result;
        }
        if (response.status() == 404) {
            cachePut(hash, ScanResult.UNAVAILABLE, now + UNKNOWN_CACHE_TTL_MS);
            log.debug("VirusTotal lookup unavailable (unknown hash)");
            return ScanResult.UNAVAILABLE;
        }
        log.debug("VirusTotal lookup unavailable (HTTP {})", response.status());
        return ScanResult.UNAVAILABLE;
    }

    private synchronized ScanResult cacheGet(String hash, long now) {
        CacheEntry entry = cache.get(hash);
        if (entry == null) {
            return null;
        }
        if (entry.expiresAtMillis() <= now) {
            cache.remove(hash);
            return null;
        }
        return entry.result();
    }

    private synchronized void cachePut(String hash, ScanResult result, long expiresAtMillis) {
        cache.put(hash, new CacheEntry(result, expiresAtMillis));
        while (cache.size() > MAX_CACHE_ENTRIES) {
            Iterator<Map.Entry<String, CacheEntry>> iterator = cache.entrySet().iterator();
            iterator.next();
            iterator.remove();
        }
    }

    private synchronized boolean acquireRateLimit(long now) {
        long windowStart = now - RATE_LIMIT_WINDOW_MS;
        while (!requestTimes.isEmpty() && requestTimes.peekFirst() <= windowStart) {
            requestTimes.removeFirst();
        }
        if (requestTimes.size() >= maxRequestsPerMinute) {
            return false;
        }
        requestTimes.addLast(now);
        return true;
    }

    private static ScanResult parseResponse(String body) {
        if (body == null || body.isBlank()) {
            return ScanResult.UNAVAILABLE;
        }
        try {
            JsonNode root = OBJECT_MAPPER.readTree(body);
            if (root == null) {
                return ScanResult.UNAVAILABLE;
            }
            JsonNode malicious = root.path("data")
                    .path("attributes")
                    .path("last_analysis_stats")
                    .get("malicious");
            if (malicious == null || !malicious.isIntegralNumber()) {
                return ScanResult.UNAVAILABLE;
            }
            long count = malicious.asLong();
            if (count < 0) {
                return ScanResult.UNAVAILABLE;
            }
            return count > 0 ? ScanResult.INFECTED : ScanResult.CLEAN;
        } catch (IOException | RuntimeException e) {
            return ScanResult.UNAVAILABLE;
        }
    }

    private static String sha256Hex(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    static String resolveApiKey(Function<String, String> propertyLookup,
                                Function<String, String> envLookup) {
        String direct = trimToNull(propertyLookup.apply(API_KEY_PROPERTY));
        if (direct == null) {
            direct = trimToNull(envLookup.apply(API_KEY_ENV));
        }
        if (direct != null) {
            return direct;
        }
        String keyFile = trimToNull(propertyLookup.apply(KEY_FILE_PROPERTY));
        if (keyFile == null) {
            keyFile = trimToNull(envLookup.apply(KEY_FILE_ENV));
        }
        if (keyFile == null) {
            keyFile = DEFAULT_KEY_FILE;
        }
        try {
            Path path = Paths.get(keyFile);
            if (!Files.isRegularFile(path)) {
                return null;
            }
            return trimToNull(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static String resolveEndpoint(Function<String, String> propertyLookup,
                                  Function<String, String> envLookup) {
        String configured = trimToNull(propertyLookup.apply(ENDPOINT_PROPERTY));
        if (configured == null) {
            configured = trimToNull(envLookup.apply(ENDPOINT_ENV));
        }
        return normalizeEndpoint(configured);
    }

    static long resolveTimeoutMs(Function<String, String> propertyLookup,
                                 Function<String, String> envLookup) {
        Long value = parseLong(trimToNull(propertyLookup.apply(TIMEOUT_PROPERTY)));
        if (value == null) {
            value = parseLong(trimToNull(envLookup.apply(TIMEOUT_ENV)));
        }
        if (value == null || value <= 0) {
            return DEFAULT_TIMEOUT_MS;
        }
        return Math.min(value, 30_000L);
    }

    static int resolveMaxRequestsPerMinute(Function<String, String> propertyLookup,
                                           Function<String, String> envLookup) {
        Integer value = parseInt(trimToNull(propertyLookup.apply(RATE_LIMIT_PROPERTY)));
        if (value == null) {
            value = parseInt(trimToNull(envLookup.apply(RATE_LIMIT_ENV)));
        }
        if (value == null || value < 0) {
            return DEFAULT_MAX_REQUESTS_PER_MINUTE;
        }
        return Math.min(value, 1_000);
    }

    private static String normalizeEndpoint(String endpoint) {
        String value = trimToNull(endpoint);
        if (value == null) {
            value = DEFAULT_ENDPOINT;
        }
        return value.endsWith("/") ? value : value + "/";
    }

    private static boolean isSha256Hex(String value) {
        if (value.length() != 64) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Long parseLong(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseInt(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @FunctionalInterface
    interface HttpTransport {
        HttpResult get(URI uri, String apiKey, Duration timeout) throws IOException, InterruptedException;
    }

    record HttpResult(int status, String body) {
    }

    private record CacheEntry(ScanResult result, long expiresAtMillis) {
    }

    private static final class JavaHttpTransport implements HttpTransport {

        private final HttpClient client;

        private JavaHttpTransport(Duration timeout) {
            this.client = HttpClient.newBuilder()
                    .connectTimeout(timeout)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
        }

        @Override
        public HttpResult get(URI uri, String apiKey, Duration timeout)
                throws IOException, InterruptedException {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(timeout)
                    .header("x-apikey", apiKey)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new HttpResult(response.statusCode(), response.body());
        }
    }
}
