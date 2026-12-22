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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Opt-in live test against the real VirusTotal API. Disabled by default so
 * unit test runs never make external requests. The API key is read from the
 * configured key file/property at runtime and is never printed.
 */
@EnabledIfSystemProperty(named = "eblocker.virustotal.liveTest", matches = "true")
public class HttpsShieldVirusTotalLiveTest {

    private static final String EICAR_HASH =
            "275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f";
    private static final String HELLO_HASH =
            "2c26b46b68ffc68ff99b453c1d30413413422d706483bfa0f98a5e886266e7ae";
    private static final String INVALID_KEY = "invalid-dummy-key";

    @Test
    public void liveLookupsAndInvalidKey() throws Exception {
        String keyFile = System.getProperty(HttpsShieldVirusTotalScanner.KEY_FILE_PROPERTY,
                HttpsShieldVirusTotalScanner.DEFAULT_KEY_FILE);
        Path path = Paths.get(keyFile);
        if (!Files.isRegularFile(path)) {
            throw new AssertionError("VirusTotal key file is not configured or not readable");
        }
        assertNotNull(HttpsShieldVirusTotalScanner.resolveApiKey(System::getProperty, System::getenv),
                "API key must be resolvable from configured key file/property/env");

        HttpsShieldVirusTotalScanner scanner = new HttpsShieldVirusTotalScanner();
        HttpsShieldMalwareScanner.ScanResult eicar = scanner.lookupHash(EICAR_HASH);
        printResult("EICAR", EICAR_HASH, HttpsShieldMalwareScanner.ScanResult.INFECTED, eicar);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.INFECTED, eicar);

        HttpsShieldMalwareScanner.ScanResult hello = scanner.lookupHash(HELLO_HASH);
        printResult("hello", HELLO_HASH, HttpsShieldMalwareScanner.ScanResult.CLEAN, hello);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN, hello);

        String unknownHash = sha256(("eblocker-virustotal-live-" + UUID.randomUUID())
                .getBytes(StandardCharsets.UTF_8));
        HttpsShieldMalwareScanner.ScanResult unknown = scanner.lookupHash(unknownHash);
        printResult("unknown", unknownHash, HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, unknown);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, unknown);

        HttpsShieldVirusTotalScanner invalidScanner = new HttpsShieldVirusTotalScanner(INVALID_KEY,
                HttpsShieldVirusTotalScanner.DEFAULT_ENDPOINT, Duration.ofMillis(4_000), 4,
                Clock.systemUTC(), null);
        HttpsShieldMalwareScanner.ScanResult invalid = invalidScanner.lookupHash(EICAR_HASH);
        printResult("invalid key (dummy)", EICAR_HASH,
                HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, invalid);
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE, invalid);
    }

    private static void printResult(String label, String hash, HttpsShieldMalwareScanner.ScanResult expected,
                                    HttpsShieldMalwareScanner.ScanResult actual) {
        System.out.println("LIVE " + label + " hash=" + hash
                + " expected=" + expected + " actual=" + actual
                + " result=" + (expected == actual ? "PASS" : "FAIL"));
    }

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }
}
