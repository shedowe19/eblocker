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
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class HttpsShieldClamAvScannerTest {

    @TempDir
    Path tempDir;

    @Test
    public void mapsClamAvExitCodes() throws Exception {
        assertEquals(HttpsShieldMalwareScanner.ScanResult.CLEAN,
                new HttpsShieldClamAvScanner(fakeScanner(0)).scan(bytes()));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.INFECTED,
                new HttpsShieldClamAvScanner(fakeScanner(1)).scan(bytes()));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                new HttpsShieldClamAvScanner(fakeScanner(2)).scan(bytes()));
    }

    @Test
    public void unavailableWhenNotConfiguredOrCommandMissing() {
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                new HttpsShieldClamAvScanner(null).scan(bytes()));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                new HttpsShieldClamAvScanner("").scan(bytes()));
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                new HttpsShieldClamAvScanner(tempDir.resolve("does-not-exist").toString()).scan(bytes()));
    }

    @Test
    public void unavailableForNullContent() throws Exception {
        assertEquals(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE,
                new HttpsShieldClamAvScanner(fakeScanner(1)).scan(null));
    }

    private String fakeScanner(int exitCode) throws Exception {
        Path script = tempDir.resolve("fake-clam-" + exitCode + ".sh");
        Files.writeString(script, "#!/bin/sh\nexit " + exitCode + "\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
        return script.toString();
    }

    private byte[] bytes() {
        return "test-content".getBytes(StandardCharsets.UTF_8);
    }
}
