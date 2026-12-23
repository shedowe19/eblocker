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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.function.Function;

/**
 * Resolves the effective VirusTotal API key and its source without ever
 * exposing the key through {@link #toString()} or status responses.
 * <p>
 * Precedence: key stored via the admin UI, then system property
 * {@value #API_KEY_PROPERTY}, environment variable {@value #API_KEY_ENV},
 * key file configured via system property {@value #KEY_FILE_PROPERTY} or
 * environment variable {@value #KEY_FILE_ENV}, and finally the default key
 * file {@value #DEFAULT_KEY_FILE}.
 */
public final class HttpsShieldVirusTotalKeyResolver {

    public static final String API_KEY_PROPERTY = "eblocker.httpsShield.virustotal.apiKey";
    public static final String API_KEY_ENV = "EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_API_KEY";
    public static final String KEY_FILE_PROPERTY = "eblocker.httpsShield.virustotal.keyFile";
    public static final String KEY_FILE_ENV = "EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_KEY_FILE";
    public static final String DEFAULT_KEY_FILE = "/opt/eblocker-icap/keys/virustotal.key";

    public enum Source {
        UI,
        SYSTEM_PROPERTY,
        ENVIRONMENT,
        KEY_FILE,
        NONE
    }

    private final Function<String, String> propertyLookup;
    private final Function<String, String> envLookup;

    public HttpsShieldVirusTotalKeyResolver(Function<String, String> propertyLookup,
                                            Function<String, String> envLookup) {
        this.propertyLookup = propertyLookup != null ? propertyLookup : key -> null;
        this.envLookup = envLookup != null ? envLookup : key -> null;
    }

    public static HttpsShieldVirusTotalKeyResolver system() {
        return new HttpsShieldVirusTotalKeyResolver(System::getProperty, System::getenv);
    }

    public Resolution resolve(String uiApiKey) {
        String uiKey = trimToNull(uiApiKey);
        if (uiKey != null) {
            return new Resolution(uiKey, Source.UI);
        }

        String direct = trimToNull(propertyLookup.apply(API_KEY_PROPERTY));
        if (direct != null) {
            return new Resolution(direct, Source.SYSTEM_PROPERTY);
        }
        direct = trimToNull(envLookup.apply(API_KEY_ENV));
        if (direct != null) {
            return new Resolution(direct, Source.ENVIRONMENT);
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
                return Resolution.NONE;
            }
            String fileKey = trimToNull(Files.readString(path, StandardCharsets.UTF_8));
            return fileKey != null ? new Resolution(fileKey, Source.KEY_FILE) : Resolution.NONE;
        } catch (IOException | RuntimeException e) {
            return Resolution.NONE;
        }
    }

    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * Resolution result. The key is intentionally kept out of {@link #toString()}
     * and equals/hashCode so accidental logging cannot disclose it.
     */
    public static final class Resolution {
        private static final Resolution NONE = new Resolution(null, Source.NONE);

        private final String apiKey;
        private final Source source;

        private Resolution(String apiKey, Source source) {
            this.apiKey = apiKey;
            this.source = source;
        }

        public String getApiKey() {
            return apiKey;
        }

        public Source getSource() {
            return source;
        }

        public boolean isConfigured() {
            return apiKey != null;
        }

        @Override
        public String toString() {
            return "Resolution{configured=" + (apiKey != null) + ", source=" + source + "}";
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Resolution)) {
                return false;
            }
            Resolution that = (Resolution) o;
            return Objects.equals(apiKey, that.apiKey) && source == that.source;
        }

        @Override
        public int hashCode() {
            return Objects.hash(apiKey, source);
        }
    }
}
