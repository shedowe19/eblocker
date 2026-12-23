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
package org.eblocker.server.common.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HttpsShieldVirusTotalKeyResolverTest {

    @TempDir
    Path tempDir;

    @Test
    public void uiKeyTakesPrecedenceOverPropertyEnvAndFile() throws Exception {
        Path keyFile = tempDir.resolve("virustotal.key");
        Files.writeString(keyFile, "file-key-1234567890", StandardCharsets.UTF_8);
        HttpsShieldVirusTotalKeyResolver resolver = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(
                        HttpsShieldVirusTotalKeyResolver.API_KEY_PROPERTY, "property-key-1234567890",
                        HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, keyFile.toString())),
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.API_KEY_ENV, "env-key-1234567890")));

        HttpsShieldVirusTotalKeyResolver.Resolution resolution = resolver.resolve("  ui-key-1234567890  ");

        assertEquals("ui-key-1234567890", resolution.getApiKey());
        assertEquals(HttpsShieldVirusTotalKeyResolver.Source.UI, resolution.getSource());
        assertTrue(resolution.isConfigured());
    }

    @Test
    public void fallbackOrderIsPropertyThenEnvThenKeyFile() throws Exception {
        Path keyFile = tempDir.resolve("virustotal.key");
        Files.writeString(keyFile, "  file-key-1234567890  ", StandardCharsets.UTF_8);

        HttpsShieldVirusTotalKeyResolver all = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(
                        HttpsShieldVirusTotalKeyResolver.API_KEY_PROPERTY, "  property-key-1234567890  ",
                        HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, keyFile.toString())),
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.API_KEY_ENV, "env-key-1234567890")));
        HttpsShieldVirusTotalKeyResolver.Resolution property = all.resolve(null);
        assertEquals("property-key-1234567890", property.getApiKey());
        assertEquals(HttpsShieldVirusTotalKeyResolver.Source.SYSTEM_PROPERTY, property.getSource());

        HttpsShieldVirusTotalKeyResolver env = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, keyFile.toString())),
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.API_KEY_ENV, "  env-key-1234567890  ")));
        HttpsShieldVirusTotalKeyResolver.Resolution environment = env.resolve(null);
        assertEquals("env-key-1234567890", environment.getApiKey());
        assertEquals(HttpsShieldVirusTotalKeyResolver.Source.ENVIRONMENT, environment.getSource());

        HttpsShieldVirusTotalKeyResolver fileFromProperty = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, keyFile.toString())),
                key -> null);
        HttpsShieldVirusTotalKeyResolver.Resolution file = fileFromProperty.resolve(null);
        assertEquals("file-key-1234567890", file.getApiKey());
        assertEquals(HttpsShieldVirusTotalKeyResolver.Source.KEY_FILE, file.getSource());

        HttpsShieldVirusTotalKeyResolver fileFromEnv = new HttpsShieldVirusTotalKeyResolver(
                key -> null,
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.KEY_FILE_ENV, keyFile.toString())));
        HttpsShieldVirusTotalKeyResolver.Resolution envFile = fileFromEnv.resolve(null);
        assertEquals("file-key-1234567890", envFile.getApiKey());
        assertEquals(HttpsShieldVirusTotalKeyResolver.Source.KEY_FILE, envFile.getSource());
    }

    @Test
    public void missingOrBlankKeysResolveToNone() throws Exception {
        Path emptyFile = tempDir.resolve("empty.key");
        Files.writeString(emptyFile, " \n\t ", StandardCharsets.UTF_8);
        Path missingFile = tempDir.resolve("missing.key");

        HttpsShieldVirusTotalKeyResolver blankUi = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(
                        HttpsShieldVirusTotalKeyResolver.API_KEY_PROPERTY, "   ",
                        HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, emptyFile.toString())),
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.API_KEY_ENV, "   ")));
        HttpsShieldVirusTotalKeyResolver.Resolution blank = blankUi.resolve("   ");
        assertNull(blank.getApiKey());
        assertEquals(HttpsShieldVirusTotalKeyResolver.Source.NONE, blank.getSource());
        assertFalse(blank.isConfigured());

        HttpsShieldVirusTotalKeyResolver missing = new HttpsShieldVirusTotalKeyResolver(
                mapLookup(Map.of(HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY, missingFile.toString())),
                key -> null);
        HttpsShieldVirusTotalKeyResolver.Resolution missingResolution = missing.resolve(null);
        assertNull(missingResolution.getApiKey());
        assertEquals(HttpsShieldVirusTotalKeyResolver.Source.NONE, missingResolution.getSource());
    }

    @Test
    public void resolutionToStringNeverContainsTheKey() {
        HttpsShieldVirusTotalKeyResolver resolver = new HttpsShieldVirusTotalKeyResolver(key -> null, key -> null);
        String secret = "synthetic-secret-key-never-in-toString";
        HttpsShieldVirusTotalKeyResolver.Resolution resolution = resolver.resolve(secret);

        assertFalse(resolution.toString().contains(secret));
        assertTrue(resolution.toString().contains("configured=true"));
        assertTrue(resolution.toString().contains("source=UI"));
    }

    private static java.util.function.Function<String, String> mapLookup(Map<String, String> values) {
        return values::get;
    }
}
