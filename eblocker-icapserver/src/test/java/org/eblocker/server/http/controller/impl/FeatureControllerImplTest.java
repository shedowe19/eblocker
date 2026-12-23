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
package org.eblocker.server.http.controller.impl;

import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.HttpsShieldMode;
import org.eblocker.server.common.service.FeatureServicePublisher;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class FeatureControllerImplTest {

    private FeatureServicePublisher featureService;
    private FeatureControllerImpl controller;
    private Response response;

    @BeforeEach
    public void setUp() {
        featureService = Mockito.mock(FeatureServicePublisher.class);
        controller = new FeatureControllerImpl(featureService);
        response = new Response();
    }

    @Test
    public void getHttpsShieldContentBlockerModeReturnsPersistedMode() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);

        Map<String, String> result = controller.getHttpsShieldContentBlockerMode(Mockito.mock(Request.class), response);

        assertEquals(Map.of("mode", "STANDARD"), result);
    }

    @Test
    public void getHttpsShieldContentBlockerModeDefaultsToOffWhenServiceReturnsNull() {
        when(featureService.getHttpsShieldMode()).thenReturn(null);

        Map<String, String> result = controller.getHttpsShieldContentBlockerMode(Mockito.mock(Request.class), response);

        assertEquals(Map.of("mode", "OFF"), result);
    }

    @Test
    public void setHttpsShieldContentBlockerModePersistsAndReturnsMode() {
        for (HttpsShieldMode mode : HttpsShieldMode.values()) {
            Request request = ControllerTestUtils.createRequest(
                    "{\"mode\":\"" + mode.name() + "\"}", HttpMethod.PUT,
                    "/api/adminconsole/https-shield/content-blocker");

            Map<String, String> result = controller.setHttpsShieldContentBlockerMode(request, response);

            assertEquals(Map.of("mode", mode.name()), result);
            verify(featureService).setHttpsShieldMode(mode);
        }
    }

    @Test
    public void setHttpsShieldContentBlockerModeAcceptsCaseInsensitiveMode() {
        Request request = ControllerTestUtils.createRequest(
                "{\"mode\":\"strict\"}", HttpMethod.PUT,
                "/api/adminconsole/https-shield/content-blocker");

        Map<String, String> result = controller.setHttpsShieldContentBlockerMode(request, response);

        assertEquals(Map.of("mode", "STRICT"), result);
        verify(featureService).setHttpsShieldMode(HttpsShieldMode.STRICT);
    }

    @Test
    public void setHttpsShieldContentBlockerModeRejectsInvalidModeWithBadRequest() {
        Request request = ControllerTestUtils.createRequest(
                "{\"mode\":\"TURBO\"}", HttpMethod.PUT,
                "/api/adminconsole/https-shield/content-blocker");

        assertThrows(BadRequestException.class, () -> controller.setHttpsShieldContentBlockerMode(request, response));
        verify(featureService, never()).setHttpsShieldMode(Mockito.any());
    }

    @Test
    public void setHttpsShieldContentBlockerModeRejectsMissingOrNonStringModeWithBadRequest() {
        Request missing = ControllerTestUtils.createRequest(
                "{}", HttpMethod.PUT, "/api/adminconsole/https-shield/content-blocker");
        assertThrows(BadRequestException.class, () -> controller.setHttpsShieldContentBlockerMode(missing, response));

        Request nonString = ControllerTestUtils.createRequest(
                "{\"mode\":1}", HttpMethod.PUT, "/api/adminconsole/https-shield/content-blocker");
        assertThrows(BadRequestException.class, () -> controller.setHttpsShieldContentBlockerMode(nonString, response));

        Request malformed = ControllerTestUtils.createRequest(
                "not-json", HttpMethod.PUT, "/api/adminconsole/https-shield/content-blocker");
        assertThrows(BadRequestException.class, () -> controller.setHttpsShieldContentBlockerMode(malformed, response));

        verify(featureService, never()).setHttpsShieldMode(Mockito.any());
    }

    @Test
    public void getHttpsShieldMediaAdblockReturnsPersistedState() {
        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);

        Map<String, Boolean> result = controller.getHttpsShieldMediaAdblock(Mockito.mock(Request.class), response);

        assertEquals(Map.of("enabled", true), result);
    }

    @Test
    public void setHttpsShieldMediaAdblockPersistsBoolean() {
        Request enable = ControllerTestUtils.createRequest(
                "{\"enabled\":true}", HttpMethod.PUT, "/api/adminconsole/https-shield/media-adblock");
        assertEquals(Map.of("enabled", true), controller.setHttpsShieldMediaAdblock(enable, response));
        verify(featureService).setHttpsShieldMediaAdblockEnabled(true);

        Request disable = ControllerTestUtils.createRequest(
                "{\"enabled\":false}", HttpMethod.PUT, "/api/adminconsole/https-shield/media-adblock");
        assertEquals(Map.of("enabled", false), controller.setHttpsShieldMediaAdblock(disable, response));
        verify(featureService).setHttpsShieldMediaAdblockEnabled(false);
    }

    @Test
    public void setHttpsShieldMediaAdblockRejectsInvalidValuesWithBadRequest() {
        for (String body : new String[]{ "{}", "{\"enabled\":\"true\"}", "{\"enabled\":1}", "not-json" }) {
            Request request = ControllerTestUtils.createRequest(
                    body, HttpMethod.PUT, "/api/adminconsole/https-shield/media-adblock");
            assertThrows(BadRequestException.class, () -> controller.setHttpsShieldMediaAdblock(request, response));
        }
        verify(featureService, never()).setHttpsShieldMediaAdblockEnabled(Mockito.anyBoolean());
    }

    @Test
    public void getHttpsShieldDownloadProtectionReturnsPersistedModeAndDefaultsToOff() {
        when(featureService.getHttpsShieldDownloadProtectionMode()).thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        assertEquals(Map.of("mode", "STRICT"),
                controller.getHttpsShieldDownloadProtection(Mockito.mock(Request.class), response));

        when(featureService.getHttpsShieldDownloadProtectionMode()).thenReturn(null);
        assertEquals(Map.of("mode", "OFF"),
                controller.getHttpsShieldDownloadProtection(Mockito.mock(Request.class), response));
    }

    @Test
    public void setHttpsShieldDownloadProtectionPersistsAllModes() {
        for (HttpsShieldDownloadProtectionMode mode : HttpsShieldDownloadProtectionMode.values()) {
            Request request = ControllerTestUtils.createRequest(
                    "{\"mode\":\"" + mode.name() + "\"}", HttpMethod.PUT,
                    "/api/adminconsole/https-shield/download-protection");
            assertEquals(Map.of("mode", mode.name()),
                    controller.setHttpsShieldDownloadProtection(request, response));
            verify(featureService).setHttpsShieldDownloadProtectionMode(mode);
        }

        Request lowercase = ControllerTestUtils.createRequest(
                "{\"mode\":\"strict\"}", HttpMethod.PUT, "/api/adminconsole/https-shield/download-protection");
        assertEquals(Map.of("mode", "STRICT"), controller.setHttpsShieldDownloadProtection(lowercase, response));
    }

    @Test
    public void setHttpsShieldDownloadProtectionRejectsInvalidValuesWithBadRequest() {
        for (String body : new String[]{ "{}", "{\"mode\":\"BOGUS\"}", "{\"mode\":1}", "not-json" }) {
            Request request = ControllerTestUtils.createRequest(
                    body, HttpMethod.PUT, "/api/adminconsole/https-shield/download-protection");
            assertThrows(BadRequestException.class, () -> controller.setHttpsShieldDownloadProtection(request, response));
        }
        verify(featureService, never()).setHttpsShieldDownloadProtectionMode(Mockito.any());
    }

    @Test
    public void getHttpsShieldVirusTotalKeyReturnsOnlyStatus() {
        when(featureService.getHttpsShieldVirusTotalKeyStatus())
                .thenReturn(Map.of("configured", true, "source", "UI"));

        Map<String, Object> result = controller.getHttpsShieldVirusTotalKey(Mockito.mock(Request.class), response);

        assertEquals(Set.of("configured", "source"), result.keySet());
        assertEquals(true, result.get("configured"));
        assertEquals("UI", result.get("source"));
        verify(featureService, never()).getHttpsShieldVirusTotalApiKey();
    }

    @Test
    public void setHttpsShieldVirusTotalKeyTrimsValidKeyAndReturnsOnlyStatus() {
        String submitted = "  synthetic-ui-vt-key-123456  ";
        String stored = submitted.trim();
        when(featureService.getHttpsShieldVirusTotalKeyStatus())
                .thenReturn(Map.of("configured", true, "source", "UI"));
        Request request = ControllerTestUtils.createRequest(
                "{\"apiKey\":\"" + submitted + "\"}", HttpMethod.PUT,
                "/api/adminconsole/https-shield/virustotal-key");

        Map<String, Object> result = controller.setHttpsShieldVirusTotalKey(request, response);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(featureService).setHttpsShieldVirusTotalApiKey(captor.capture());
        assertEquals(stored, captor.getValue());
        assertEquals(Set.of("configured", "source"), result.keySet());
        assertEquals(true, result.get("configured"));
        assertEquals("UI", result.get("source"));
        assertFalse(result.toString().contains(stored));
        assertFalse(result.values().stream().anyMatch(value -> String.valueOf(value).contains(stored)));
    }

    @Test
    public void setHttpsShieldVirusTotalKeyRejectsInvalidValuesWithHelpfulBadRequest() {
        String tooLong = "a".repeat(FeatureControllerImpl.VIRUSTOTAL_API_KEY_MAX_LENGTH + 1);
        String secretWithSpace = "synthetic-secret-key with-space";
        String secretWithNewline = "synthetic-secret-key\nX-Injected: 1";
        String secretWithUnicode = "synthetic-secret-key-\u00e4\u00f6\u00fc";
        Map<String, String> bodiesAndExpectedMessages = Map.of(
                "{}", "apiKey",
                "{\"apiKey\":null}", "string",
                "{\"apiKey\":1}", "string",
                "{\"apiKey\":\"   \"}", "must not be empty",
                "{\"apiKey\":\"short-key\"}", "too short",
                "{\"apiKey\":\"" + tooLong + "\"}", "too long",
                "{\"apiKey\":\"" + secretWithSpace + "\"}", "invalid characters",
                "{\"apiKey\":\"" + secretWithNewline.replace("\n", "\\n") + "\"}", "invalid characters",
                "{\"apiKey\":\"" + secretWithUnicode + "\"}", "invalid characters",
                "{\"apiKey\":\"synthetic-secret-without-closing-brace", "JSON object"
        );

        for (Map.Entry<String, String> testCase : bodiesAndExpectedMessages.entrySet()) {
            Request request = ControllerTestUtils.createRequest(
                    testCase.getKey(), HttpMethod.PUT,
                    "/api/adminconsole/https-shield/virustotal-key");
            BadRequestException error = assertThrows(BadRequestException.class,
                    () -> controller.setHttpsShieldVirusTotalKey(request, response));
            assertEquals(400, error.getHttpStatus().code());
            assertTrue(error.getMessage().contains(testCase.getValue()),
                    "unexpected message: " + error.getMessage());
            assertFalse(error.getMessage().contains("synthetic-secret"));
            assertFalse(error.getMessage().contains("short-key"));
        }

        verify(featureService, never()).setHttpsShieldVirusTotalApiKey(Mockito.any());
    }

    @Test
    public void setHttpsShieldVirusTotalKeyAcceptsAllowedPunctuationAndBoundaryLengths() {
        String minKey = "Abc123._-Abc1234";
        String maxKey = "a".repeat(FeatureControllerImpl.VIRUSTOTAL_API_KEY_MAX_LENGTH);
        for (String key : new String[]{ minKey, maxKey }) {
            Request request = ControllerTestUtils.createRequest(
                    "{\"apiKey\":\"" + key + "\"}", HttpMethod.PUT,
                    "/api/adminconsole/https-shield/virustotal-key");
            controller.setHttpsShieldVirusTotalKey(request, response);
            verify(featureService).setHttpsShieldVirusTotalApiKey(key);
        }
    }

    @Test
    public void deleteHttpsShieldVirusTotalKeyRemovesKeyAndReturnsStatus() {
        when(featureService.getHttpsShieldVirusTotalKeyStatus())
                .thenReturn(Map.of("configured", true, "source", "KEY_FILE"));

        Map<String, Object> result = controller.deleteHttpsShieldVirusTotalKey(
                Mockito.mock(Request.class), response);

        verify(featureService).deleteHttpsShieldVirusTotalApiKey();
        assertEquals(Map.of("configured", true, "source", "KEY_FILE"), result);
    }
}
