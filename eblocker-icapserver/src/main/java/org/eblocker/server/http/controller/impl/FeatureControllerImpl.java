/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.CompressionMode;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.HttpsShieldMode;
import org.eblocker.server.common.service.FeatureServicePublisher;
import org.eblocker.server.http.controller.FeatureController;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

import jakarta.ws.rs.BadRequestException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@Singleton
public class FeatureControllerImpl implements FeatureController {

    static final int VIRUSTOTAL_API_KEY_MIN_LENGTH = 16;
    static final int VIRUSTOTAL_API_KEY_MAX_LENGTH = 128;
    private static final String VIRUSTOTAL_API_KEY_CHARACTERS = "letters, digits, '.', '_' and '-'";

    private final FeatureServicePublisher featureService;

    @Inject
    public FeatureControllerImpl(FeatureServicePublisher featureService) {
        this.featureService = featureService;
    }

    @Override
    public CompressionMode getCompressionMode(Request request, Response response) {
        return featureService.getCompressionMode();
    }

    @Override
    public CompressionMode setCompressionMode(Request request, Response response) {
        try {
            CompressionMode mode = CompressionMode.valueOf(request.getBody().toString(StandardCharsets.UTF_8));
            featureService.setCompressionMode(mode);
            return featureService.getCompressionMode();
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("unknown compression mode");
        }
    }

    @Override
    public Map<String, String> getHttpsShieldContentBlockerMode(Request request, Response response) {
        HttpsShieldMode mode = featureService.getHttpsShieldMode();
        return Map.of("mode", (mode != null ? mode : HttpsShieldMode.OFF).name());
    }

    @Override
    public Map<String, String> setHttpsShieldContentBlockerMode(Request request, Response response) {
        Map<?, ?> body;
        try {
            body = request.getBodyAs(Map.class);
        } catch (RuntimeException e) {
            throw new org.eblocker.server.http.web.exception.BadRequestException("invalid HTTPS shield mode");
        }
        Object rawMode = body != null ? body.get("mode") : null;
        if (!(rawMode instanceof String)) {
            throw new org.eblocker.server.http.web.exception.BadRequestException("invalid HTTPS shield mode");
        }
        HttpsShieldMode mode;
        try {
            mode = HttpsShieldMode.valueOf(((String) rawMode).trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new org.eblocker.server.http.web.exception.BadRequestException("invalid HTTPS shield mode");
        }
        featureService.setHttpsShieldMode(mode);
        return Map.of("mode", mode.name());
    }

    @Override
    public Map<String, Boolean> getHttpsShieldMediaAdblock(Request request, Response response) {
        return Map.of("enabled", featureService.getHttpsShieldMediaAdblockEnabled());
    }

    @Override
    public Map<String, Boolean> setHttpsShieldMediaAdblock(Request request, Response response) {
        Map<?, ?> body;
        try {
            body = request.getBodyAs(Map.class);
        } catch (RuntimeException e) {
            throw new org.eblocker.server.http.web.exception.BadRequestException("invalid HTTPS shield media adblock setting");
        }
        Object rawEnabled = body != null ? body.get("enabled") : null;
        if (!(rawEnabled instanceof Boolean)) {
            throw new org.eblocker.server.http.web.exception.BadRequestException("invalid HTTPS shield media adblock setting");
        }
        boolean enabled = (Boolean) rawEnabled;
        featureService.setHttpsShieldMediaAdblockEnabled(enabled);
        return Map.of("enabled", enabled);
    }

    @Override
    public Map<String, String> getHttpsShieldDownloadProtection(Request request, Response response) {
        HttpsShieldDownloadProtectionMode mode = featureService.getHttpsShieldDownloadProtectionMode();
        return Map.of("mode", (mode != null ? mode : HttpsShieldDownloadProtectionMode.OFF).name());
    }

    @Override
    public Map<String, String> setHttpsShieldDownloadProtection(Request request, Response response) {
        Map<?, ?> body;
        try {
            body = request.getBodyAs(Map.class);
        } catch (RuntimeException e) {
            throw new org.eblocker.server.http.web.exception.BadRequestException("invalid HTTPS shield download protection mode");
        }
        Object rawMode = body != null ? body.get("mode") : null;
        if (!(rawMode instanceof String)) {
            throw new org.eblocker.server.http.web.exception.BadRequestException("invalid HTTPS shield download protection mode");
        }
        HttpsShieldDownloadProtectionMode mode;
        try {
            mode = HttpsShieldDownloadProtectionMode.valueOf(((String) rawMode).trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new org.eblocker.server.http.web.exception.BadRequestException("invalid HTTPS shield download protection mode");
        }
        featureService.setHttpsShieldDownloadProtectionMode(mode);
        return Map.of("mode", mode.name());
    }

    @Override
    public Map<String, Object> getHttpsShieldVirusTotalKey(Request request, Response response) {
        return featureService.getHttpsShieldVirusTotalKeyStatus();
    }

    @Override
    public Map<String, Object> setHttpsShieldVirusTotalKey(Request request, Response response) {
        Map<?, ?> body;
        try {
            body = request.getBodyAs(Map.class);
        } catch (RuntimeException e) {
            throw new org.eblocker.server.http.web.exception.BadRequestException(
                    "request body must be a JSON object with an 'apiKey' field");
        }
        if (body == null) {
            throw new org.eblocker.server.http.web.exception.BadRequestException(
                    "request body must be a JSON object with an 'apiKey' field");
        }
        String apiKey = validateVirusTotalApiKey(body.get("apiKey"));
        featureService.setHttpsShieldVirusTotalApiKey(apiKey);
        return featureService.getHttpsShieldVirusTotalKeyStatus();
    }

    @Override
    public Map<String, Object> deleteHttpsShieldVirusTotalKey(Request request, Response response) {
        featureService.deleteHttpsShieldVirusTotalApiKey();
        return featureService.getHttpsShieldVirusTotalKeyStatus();
    }

    private static String validateVirusTotalApiKey(Object rawApiKey) {
        if (!(rawApiKey instanceof String)) {
            throw new org.eblocker.server.http.web.exception.BadRequestException(
                    "VirusTotal API key must be provided as string field 'apiKey'");
        }
        String apiKey = ((String) rawApiKey).trim();
        if (apiKey.isEmpty()) {
            throw new org.eblocker.server.http.web.exception.BadRequestException(
                    "VirusTotal API key must not be empty");
        }
        if (apiKey.length() < VIRUSTOTAL_API_KEY_MIN_LENGTH) {
            throw new org.eblocker.server.http.web.exception.BadRequestException(
                    "VirusTotal API key is too short (minimum " + VIRUSTOTAL_API_KEY_MIN_LENGTH + " characters)");
        }
        if (apiKey.length() > VIRUSTOTAL_API_KEY_MAX_LENGTH) {
            throw new org.eblocker.server.http.web.exception.BadRequestException(
                    "VirusTotal API key is too long (maximum " + VIRUSTOTAL_API_KEY_MAX_LENGTH + " characters)");
        }
        for (int i = 0; i < apiKey.length(); i++) {
            char c = apiKey.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-';
            if (!allowed) {
                throw new org.eblocker.server.http.web.exception.BadRequestException(
                        "VirusTotal API key contains invalid characters; allowed are " + VIRUSTOTAL_API_KEY_CHARACTERS);
            }
        }
        return apiKey;
    }
}
