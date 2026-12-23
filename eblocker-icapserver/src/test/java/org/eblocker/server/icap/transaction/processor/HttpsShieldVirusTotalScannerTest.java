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

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.eblocker.server.common.service.HttpsShieldVirusTotalKeyResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HttpsShieldVirusTotalScannerTest {

    private static final String API_KEY = "test-vt-key-never-logged";
    private static final String ENDPOINT = "https://vt.example.test/api/v3/files/";
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    @TempDir
    Path tempDir;

    @Test
    public void maliciousResponseReturnsInfectedAndSendsHashAndKey() throws Exception {
        byte[] content = "malicious test content".getBytes(StandardCharsets.UTF_8);
        String hash = sha256(content);
        HttpsShieldVirusTotalScanner.HttpTransport transport = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
        when(transport.get(any(), anyString(), any())).thenReturn(new HttpsShieldVirusTotalScanner.HttpResult(200,
                "{\"data\":{\"attributes\":{\"last_analysis_stats\":"
                        + "{\"malicious\":3,\"suspicious\":1,\"undetected\":60}}}}"));

        // Endpoint without trailing slash is normalized.
        HttpsShieldVirusTotalScanner scanner = new HttpsShieldVirusTotalScanner(API_KEY,
                "https://vt.example.test/api/v3/files", TIMEOUT, 10, new MutableClock(0), transport);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.INFECTED, scanner.scan(content));
        verify(transport).get(eq(URI.create(ENDPOINT + hash)), eq(API_KEY), eq(TIMEOUT));
    }

    @Test
    public void cleanResponseReturnsClean() throws Exception {
        byte[] content = "hello".getBytes(StandardCharsets.UTF_8);
        String hash = sha256(content);
        HttpsShieldVirusTotalScanner.HttpTransport transport = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
        when(transport.get(any(), anyString(), any())).thenReturn(new HttpsShieldVirusTotalScanner.HttpResult(200,
                "{\"data\":{\"attributes\":{\"last_analysis_stats\":"
                        + "{\"malicious\":0,\"suspicious\":0,\"undetected\":70}}}}"));

        HttpsShieldVirusTotalScanner scanner = scanner(transport, new MutableClock(0));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, scanner.scan(content));
        verify(transport).get(eq(URI.create(ENDPOINT + hash)), eq(API_KEY), eq(TIMEOUT));
    }

    @Test
    public void notFoundReturnsUnavailable() throws Exception {
        HttpsShieldVirusTotalScanner.HttpTransport transport = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
        when(transport.get(any(), anyString(), any()))
                .thenReturn(new HttpsShieldVirusTotalScanner.HttpResult(404, "{\"error\":{\"code\":\"NotFoundError\"}}"));

        HttpsShieldVirusTotalScanner scanner = scanner(transport, new MutableClock(0));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                scanner.scan("unknown".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void authQuotaServerAndMalformedResponsesReturnUnavailable() throws Exception {
        byte[] content = "content".getBytes(StandardCharsets.UTF_8);
        for (int status : new int[]{ 401, 403, 429, 500, 502, 503 }) {
            HttpsShieldVirusTotalScanner.HttpTransport transport = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
            when(transport.get(any(), anyString(), any()))
                    .thenReturn(new HttpsShieldVirusTotalScanner.HttpResult(status, "{\"error\":\"failed\"}"));
            HttpsShieldVirusTotalScanner scanner = scanner(transport, new MutableClock(0));
            assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.scan(content),
                    "HTTP " + status + " must fail open");
        }

        String[] malformedBodies = new String[]{
                "",
                "not json",
                "{}",
                "{\"data\":{\"attributes\":{\"last_analysis_stats\":{}}}}",
                "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":\"1\"}}}}",
                "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":-1}}}}"
        };
        for (String body : malformedBodies) {
            HttpsShieldVirusTotalScanner.HttpTransport transport = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
            when(transport.get(any(), anyString(), any()))
                    .thenReturn(new HttpsShieldVirusTotalScanner.HttpResult(200, body));
            HttpsShieldVirusTotalScanner scanner = scanner(transport, new MutableClock(0));
            assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.scan(content),
                    "Malformed body must fail open: " + body);
        }
    }

    @Test
    public void timeoutNetworkErrorAndInterruptionReturnUnavailable() throws Exception {
        byte[] content = "content".getBytes(StandardCharsets.UTF_8);
        Throwable[] failures = new Throwable[]{
                new HttpTimeoutException("timeout"),
                new IOException("network down")
        };
        for (Throwable failure : failures) {
            HttpsShieldVirusTotalScanner.HttpTransport transport = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
            when(transport.get(any(), anyString(), any())).thenThrow(failure);
            HttpsShieldVirusTotalScanner scanner = scanner(transport, new MutableClock(0));
            assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.scan(content));
        }

        HttpsShieldVirusTotalScanner.HttpTransport interrupted = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
        when(interrupted.get(any(), anyString(), any())).thenThrow(new InterruptedException("interrupted"));
        HttpsShieldVirusTotalScanner scanner = scanner(interrupted, new MutableClock(0));
        try {
            assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.scan(content));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    public void disabledOrMissingKeyMakesNoRequest() throws Exception {
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                HttpsShieldVirusTotalScanner.disabled().scan("content".getBytes(StandardCharsets.UTF_8)));

        HttpsShieldVirusTotalScanner.HttpTransport transport = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
        HttpsShieldVirusTotalScanner scanner = new HttpsShieldVirusTotalScanner(null, ENDPOINT, TIMEOUT, 10,
                new MutableClock(0), transport);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                scanner.scan("content".getBytes(StandardCharsets.UTF_8)));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.scan(null));
        verify(transport, times(0)).get(any(), anyString(), any());
    }

    @Test
    public void keyResolutionUsesPropertyEnvAndTrimmedKeyFile() throws Exception {
        Path keyFile = tempDir.resolve("virustotal.key");
        Files.writeString(keyFile, "  file-key-value \n", StandardCharsets.UTF_8);

        Function<String, String> noProperties = key -> null;
        Function<String, String> noEnv = key -> null;

        assertEquals("prop-key",
                HttpsShieldVirusTotalScanner.resolveApiKey(
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.API_KEY_PROPERTY, "  prop-key  ")), noEnv));
        assertEquals("env-key",
                HttpsShieldVirusTotalScanner.resolveApiKey(noProperties,
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.API_KEY_ENV, "  env-key  "))));
        assertEquals("env-key",
                HttpsShieldVirusTotalScanner.resolveApiKey(
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.API_KEY_PROPERTY, "   ")),
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.API_KEY_ENV, "env-key"))));
        assertEquals("file-key-value",
                HttpsShieldVirusTotalScanner.resolveApiKey(
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.KEY_FILE_PROPERTY, keyFile.toString())),
                        noEnv));
        assertEquals("file-key-value",
                HttpsShieldVirusTotalScanner.resolveApiKey(noProperties,
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.KEY_FILE_ENV, keyFile.toString()))));

        Path emptyFile = tempDir.resolve("empty.key");
        Files.writeString(emptyFile, " \n\t ", StandardCharsets.UTF_8);
        assertNull(HttpsShieldVirusTotalScanner.resolveApiKey(
                mapLookup(Map.of(HttpsShieldVirusTotalScanner.KEY_FILE_PROPERTY, emptyFile.toString())), noEnv));
        assertNull(HttpsShieldVirusTotalScanner.resolveApiKey(
                mapLookup(Map.of(HttpsShieldVirusTotalScanner.KEY_FILE_PROPERTY,
                        tempDir.resolve("missing.key").toString())), noEnv));
        assertNull(HttpsShieldVirusTotalScanner.resolveApiKey(
                mapLookup(Map.of(HttpsShieldVirusTotalScanner.KEY_FILE_PROPERTY, tempDir.toString())), noEnv));
    }

    @Test
    public void endpointTimeoutAndRateLimitConfigurationResolution() {
        Function<String, String> noProperties = key -> null;
        Function<String, String> noEnv = key -> null;

        assertEquals(HttpsShieldVirusTotalScanner.DEFAULT_ENDPOINT,
                HttpsShieldVirusTotalScanner.resolveEndpoint(noProperties, noEnv));
        assertEquals("https://vt.local/api/v3/files/",
                HttpsShieldVirusTotalScanner.resolveEndpoint(
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.ENDPOINT_PROPERTY,
                                "https://vt.local/api/v3/files")), noEnv));
        assertEquals("https://vt.local/env/",
                HttpsShieldVirusTotalScanner.resolveEndpoint(noProperties,
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.ENDPOINT_ENV, "https://vt.local/env/"))));

        assertEquals(HttpsShieldVirusTotalScanner.DEFAULT_TIMEOUT_MS,
                HttpsShieldVirusTotalScanner.resolveTimeoutMs(noProperties, noEnv));
        assertEquals(2500L,
                HttpsShieldVirusTotalScanner.resolveTimeoutMs(
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.TIMEOUT_PROPERTY, "2500")), noEnv));
        assertEquals(HttpsShieldVirusTotalScanner.DEFAULT_TIMEOUT_MS,
                HttpsShieldVirusTotalScanner.resolveTimeoutMs(
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.TIMEOUT_PROPERTY, "invalid")), noEnv));
        assertEquals(1500L,
                HttpsShieldVirusTotalScanner.resolveTimeoutMs(noProperties,
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.TIMEOUT_ENV, "1500"))));

        assertEquals(HttpsShieldVirusTotalScanner.DEFAULT_MAX_REQUESTS_PER_MINUTE,
                HttpsShieldVirusTotalScanner.resolveMaxRequestsPerMinute(noProperties, noEnv));
        assertEquals(9,
                HttpsShieldVirusTotalScanner.resolveMaxRequestsPerMinute(
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.RATE_LIMIT_PROPERTY, "9")), noEnv));
        assertEquals(HttpsShieldVirusTotalScanner.DEFAULT_MAX_REQUESTS_PER_MINUTE,
                HttpsShieldVirusTotalScanner.resolveMaxRequestsPerMinute(
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.RATE_LIMIT_PROPERTY, "-1")), noEnv));
        assertEquals(2,
                HttpsShieldVirusTotalScanner.resolveMaxRequestsPerMinute(noProperties,
                        mapLookup(Map.of(HttpsShieldVirusTotalScanner.RATE_LIMIT_ENV, "2"))));
    }

    @Test
    public void cachePreventsSecondRequestAndExpiresAfterTtl() throws Exception {
        byte[] content = "cache content".getBytes(StandardCharsets.UTF_8);
        MutableClock clock = new MutableClock(0);
        AtomicInteger calls = new AtomicInteger();
        HttpsShieldVirusTotalScanner.HttpTransport transport = (uri, key, timeout) -> {
            int call = calls.incrementAndGet();
            return new HttpsShieldVirusTotalScanner.HttpResult(200,
                    call == 1
                            ? "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":0}}}}"
                            : "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":1}}}}");
        };

        // Rate limit of one request also proves that a cache hit does not consume request budget.
        HttpsShieldVirusTotalScanner scanner = new HttpsShieldVirusTotalScanner(API_KEY, ENDPOINT, TIMEOUT,
                1, clock, transport);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, scanner.scan(content));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, scanner.scan(content));
        assertEquals(1, calls.get());

        clock.advance(Duration.ofHours(1).plusMillis(1));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.INFECTED, scanner.scan(content));
        assertEquals(2, calls.get());
    }

    @Test
    public void unknownResultIsCachedBriefly() throws Exception {
        MutableClock clock = new MutableClock(0);
        AtomicInteger calls = new AtomicInteger();
        HttpsShieldVirusTotalScanner.HttpTransport transport = (uri, key, timeout) -> {
            calls.incrementAndGet();
            return new HttpsShieldVirusTotalScanner.HttpResult(404, "{}");
        };
        HttpsShieldVirusTotalScanner scanner = new HttpsShieldVirusTotalScanner(API_KEY, ENDPOINT, TIMEOUT,
                10, clock, transport);
        byte[] content = "unknown content".getBytes(StandardCharsets.UTF_8);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.scan(content));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.scan(content));
        assertEquals(1, calls.get());

        clock.advance(Duration.ofMinutes(5).plusMillis(1));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.scan(content));
        assertEquals(2, calls.get());
    }

    @Test
    public void cacheIsBoundedToMaxEntries() throws Exception {
        MutableClock clock = new MutableClock(0);
        AtomicInteger calls = new AtomicInteger();
        HttpsShieldVirusTotalScanner.HttpTransport transport = (uri, key, timeout) -> {
            calls.incrementAndGet();
            return new HttpsShieldVirusTotalScanner.HttpResult(200,
                    "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":0}}}}");
        };
        HttpsShieldVirusTotalScanner scanner = new HttpsShieldVirusTotalScanner(API_KEY, ENDPOINT, TIMEOUT,
                1000, clock, transport);
        for (int i = 0; i <= HttpsShieldVirusTotalScanner.MAX_CACHE_ENTRIES; i++) {
            assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN,
                    scanner.scan(("cache-" + i).getBytes(StandardCharsets.UTF_8)));
        }
        int callsAfterFill = calls.get();
        assertEquals(HttpsShieldVirusTotalScanner.MAX_CACHE_ENTRIES + 1, callsAfterFill);

        // The oldest entry was evicted, the newest is still cached.
        scanner.scan("cache-0".getBytes(StandardCharsets.UTF_8));
        assertEquals(callsAfterFill + 1, calls.get());
        scanner.scan(("cache-" + HttpsShieldVirusTotalScanner.MAX_CACHE_ENTRIES)
                .getBytes(StandardCharsets.UTF_8));
        assertEquals(callsAfterFill + 1, calls.get());
    }

    @Test
    public void rateLimitReturnsUnavailableWithoutRequestAndRecoversAfterWindow() throws Exception {
        MutableClock clock = new MutableClock(0);
        AtomicInteger calls = new AtomicInteger();
        HttpsShieldVirusTotalScanner.HttpTransport transport = (uri, key, timeout) -> {
            calls.incrementAndGet();
            return new HttpsShieldVirusTotalScanner.HttpResult(200,
                    "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":0}}}}");
        };
        HttpsShieldVirusTotalScanner scanner = new HttpsShieldVirusTotalScanner(API_KEY, ENDPOINT, TIMEOUT,
                2, clock, transport);

        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN,
                scanner.scan("one".getBytes(StandardCharsets.UTF_8)));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN,
                scanner.scan("two".getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, calls.get());

        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                scanner.scan("three".getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, calls.get());

        clock.advance(Duration.ofSeconds(60));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN,
                scanner.scan("three".getBytes(StandardCharsets.UTF_8)));
        assertEquals(3, calls.get());
    }

    @Test
    public void uiKeyTakesPrecedenceAndChangesApplyDynamicallyWithoutRestart() throws Exception {
        Path keyFile = tempDir.resolve("virustotal.key");
        Files.writeString(keyFile, "file-fallback-key-123456", StandardCharsets.UTF_8);
        HttpsShieldVirusTotalKeyResolver resolver = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(
                        HttpsShieldVirusTotalKeyResolver.API_KEY_PROPERTY, "property-fallback-key-123456",
                        HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, keyFile.toString())),
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.API_KEY_ENV, "env-fallback-key-123456")));
        AtomicReference<String> uiKey = new AtomicReference<>();
        List<String> keysUsed = Collections.synchronizedList(new ArrayList<>());
        HttpsShieldVirusTotalScanner.HttpTransport transport = (uri, key, timeout) -> {
            keysUsed.add(key);
            return new HttpsShieldVirusTotalScanner.HttpResult(200,
                    "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":0}}}}");
        };
        HttpsShieldVirusTotalScanner scanner = new HttpsShieldVirusTotalScanner(
                uiKey::get, resolver, ENDPOINT, TIMEOUT, 10, new MutableClock(0), transport);
        byte[] content = "dynamic ui key content".getBytes(StandardCharsets.UTF_8);

        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, scanner.scan(content));
        assertEquals(List.of("property-fallback-key-123456"), keysUsed);

        uiKey.set("  ui-key-first-1234567890  ");
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, scanner.scan(content));
        assertEquals(List.of("property-fallback-key-123456", "ui-key-first-1234567890"), keysUsed);

        uiKey.set("ui-key-second-123456789");
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, scanner.scan(content));
        assertEquals(List.of("property-fallback-key-123456", "ui-key-first-1234567890",
                "ui-key-second-123456789"), keysUsed);

        uiKey.set("   ");
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, scanner.scan(content));
        assertEquals(List.of("property-fallback-key-123456", "ui-key-first-1234567890",
                "ui-key-second-123456789", "property-fallback-key-123456"), keysUsed);
    }

    @Test
    public void uiKeyDeletionFallsBackToEnvThenFileAndNoKeyDisablesScanner() throws Exception {
        Path keyFile = tempDir.resolve("virustotal.key");
        Files.writeString(keyFile, "file-fallback-key-123456", StandardCharsets.UTF_8);
        byte[] content = "fallback content".getBytes(StandardCharsets.UTF_8);

        // UI key -> environment key -> fallback when UI key is removed.
        AtomicReference<String> envUiKey = new AtomicReference<>("ui-env-key-1234567890");
        List<String> envKeys = new ArrayList<>();
        HttpsShieldVirusTotalKeyResolver envResolver = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, keyFile.toString())),
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.API_KEY_ENV, "env-fallback-key-123456")));
        HttpsShieldVirusTotalScanner envScanner = new HttpsShieldVirusTotalScanner(
                envUiKey::get, envResolver, ENDPOINT, TIMEOUT, 10, new MutableClock(0),
                (uri, key, timeout) -> {
                    envKeys.add(key);
                    return new HttpsShieldVirusTotalScanner.HttpResult(200,
                            "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":0}}}}");
                });
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, envScanner.scan(content));
        envUiKey.set(null);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, envScanner.scan(content));
        assertEquals(List.of("ui-env-key-1234567890", "env-fallback-key-123456"), envKeys);

        // No UI key and no env key -> configured key file is used.
        List<String> fileKeys = new ArrayList<>();
        HttpsShieldVirusTotalKeyResolver fileResolver = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, keyFile.toString())),
                key -> null);
        HttpsShieldVirusTotalScanner fileScanner = new HttpsShieldVirusTotalScanner(
                () -> null, fileResolver, ENDPOINT, TIMEOUT, 10, new MutableClock(0),
                (uri, key, timeout) -> {
                    fileKeys.add(key);
                    return new HttpsShieldVirusTotalScanner.HttpResult(200,
                            "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":0}}}}");
                });
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, fileScanner.scan(content));
        assertEquals(List.of("file-fallback-key-123456"), fileKeys);

        // Missing fallback: scanner is enabled only while a UI key exists and disables again on delete.
        AtomicReference<String> optionalUiKey = new AtomicReference<>();
        List<String> optionalKeys = new ArrayList<>();
        HttpsShieldVirusTotalKeyResolver noFallbackResolver = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY,
                        tempDir.resolve("missing.key").toString())),
                key -> null);
        HttpsShieldVirusTotalScanner optionalScanner = new HttpsShieldVirusTotalScanner(
                optionalUiKey::get, noFallbackResolver, ENDPOINT, TIMEOUT, 10, new MutableClock(0),
                (uri, key, timeout) -> {
                    optionalKeys.add(key);
                    return new HttpsShieldVirusTotalScanner.HttpResult(200,
                            "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":0}}}}");
                });
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, optionalScanner.scan(content));
        optionalUiKey.set("ui-only-key-1234567890");
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, optionalScanner.scan(content));
        optionalUiKey.set(null);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, optionalScanner.scan(content));
        assertEquals(List.of("ui-only-key-1234567890"), optionalKeys);
    }

    @Test
    public void uiKeySupplierFailureFailsOpenToFallback() throws Exception {
        Path keyFile = tempDir.resolve("virustotal.key");
        Files.writeString(keyFile, "file-fallback-key-123456", StandardCharsets.UTF_8);
        HttpsShieldVirusTotalKeyResolver resolver = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, keyFile.toString())),
                key -> null);
        List<String> keysUsed = new ArrayList<>();
        HttpsShieldVirusTotalScanner scanner = new HttpsShieldVirusTotalScanner(
                () -> {
                    throw new IllegalStateException("simulated lookup failure");
                },
                resolver, ENDPOINT, TIMEOUT, 10, new MutableClock(0),
                (uri, key, timeout) -> {
                    keysUsed.add(key);
                    return new HttpsShieldVirusTotalScanner.HttpResult(200,
                            "{\"data\":{\"attributes\":{\"last_analysis_stats\":{\"malicious\":0}}}}");
                });

        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN,
                scanner.scan("content".getBytes(StandardCharsets.UTF_8)));
        assertEquals(List.of("file-fallback-key-123456"), keysUsed);
    }

    @Test
    public void lookupHashRejectsInvalidHashWithoutRequest() throws Exception {
        HttpsShieldVirusTotalScanner.HttpTransport transport = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
        HttpsShieldVirusTotalScanner scanner = scanner(transport, new MutableClock(0));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.lookupHash(null));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, scanner.lookupHash("not-a-sha256"));
        verify(transport, times(0)).get(any(), anyString(), any());
    }

    @Test
    public void apiKeyIsNeverLogged() throws Exception {
        Logger logger = (Logger) LogManager.getLogger(HttpsShieldVirusTotalScanner.class);
        Configuration configuration = logger.getContext().getConfiguration();
        LoggerConfig loggerConfig = configuration.getLoggerConfig(logger.getName());
        Level previousLevel = loggerConfig.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        loggerConfig.addAppender(appender, Level.DEBUG, null);
        loggerConfig.setLevel(Level.DEBUG);
        logger.getContext().updateLoggers();

        try {
            HttpsShieldVirusTotalScanner.HttpTransport transport = mock(HttpsShieldVirusTotalScanner.HttpTransport.class);
            when(transport.get(any(), anyString(), any()))
                    .thenReturn(new HttpsShieldVirusTotalScanner.HttpResult(500, "{\"error\":\"failed\"}"));
            HttpsShieldVirusTotalScanner scanner = scanner(transport, new MutableClock(0));
            assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                    scanner.scan("log content".getBytes(StandardCharsets.UTF_8)));
        } finally {
            loggerConfig.removeAppender(appender.getName());
            appender.stop();
            loggerConfig.setLevel(previousLevel);
            logger.getContext().updateLoggers();
        }

        assertFalse(appender.getMessages().isEmpty());
        for (String message : appender.getMessages()) {
            assertFalse(message.contains(API_KEY));
        }
    }

    private HttpsShieldVirusTotalScanner scanner(HttpsShieldVirusTotalScanner.HttpTransport transport,
                                                  MutableClock clock) {
        return new HttpsShieldVirusTotalScanner(API_KEY, ENDPOINT, TIMEOUT, 10, clock, transport);
    }

    private static Function<String, String> mapLookup(Map<String, String> values) {
        return values::get;
    }

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    private static final class MutableClock extends Clock {
        private long millis;

        private MutableClock(long millis) {
            this.millis = millis;
        }

        private void advance(Duration duration) {
            millis += duration.toMillis();
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }

    private static class CapturingAppender extends AbstractAppender {
        private final List<String> messages = new ArrayList<>();

        private CapturingAppender() {
            super("capturing", null, PatternLayout.newBuilder().withPattern("%m").build(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLoggerName().equals(HttpsShieldVirusTotalScanner.class.getName())) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }

        private List<String> getMessages() {
            return messages;
        }
    }
}
