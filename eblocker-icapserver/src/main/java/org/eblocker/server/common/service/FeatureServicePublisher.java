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
package org.eblocker.server.common.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.CompressionMode;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.HttpsShieldMode;
import org.eblocker.server.common.pubsub.Channels;
import org.eblocker.server.common.pubsub.PubSubService;

import java.util.Map;

/**
 * Service class to manage some simple eBlocker feature settings.
 */
@Singleton
public class FeatureServicePublisher implements FeatureService {

    private final DataSource dataSource;

    private final PubSubService pubSubService;

    private final HttpsShieldVirusTotalKeyResolver virusTotalKeyResolver;

    @Inject
    public FeatureServicePublisher(DataSource dataSource, PubSubService pubSubService) {
        this(dataSource, pubSubService, HttpsShieldVirusTotalKeyResolver.system());
    }

    FeatureServicePublisher(DataSource dataSource, PubSubService pubSubService,
                            HttpsShieldVirusTotalKeyResolver virusTotalKeyResolver) {
        this.dataSource = dataSource;
        this.pubSubService = pubSubService;
        this.virusTotalKeyResolver = virusTotalKeyResolver != null
                ? virusTotalKeyResolver
                : HttpsShieldVirusTotalKeyResolver.system();
    }

    @Override
    public boolean getWebRTCBlockingState() {
        return dataSource.getWebRTCBlockingState();
    }

    public void setWebRTCBlockingState(boolean webRTCBlockingState) {
        dataSource.setWebRTCBlockingState(webRTCBlockingState);
        triggerReload();
    }

    @Override
    public boolean getHTTPRefererRemovingState() {
        return dataSource.getHTTPRefererRemovingState();
    }

    public void setHTTPRefererRemovingState(boolean httpRefererRemovingState) {
        dataSource.setHTTPRefererRemovingState(httpRefererRemovingState);
        triggerReload();
    }

    @Override
    public boolean getGoogleCaptivePortalRedirectorState() {
        return dataSource.getGoogleCaptivePortalRedirectorState();
    }

    public void setGoogleCaptivePortalRedirectorState(boolean googleCaptivePortalRedirectorState) {
        dataSource.setGoogleCaptivePortalRedirectorState(googleCaptivePortalRedirectorState);
        triggerReload();
    }

    @Override
    public CompressionMode getCompressionMode() {
        return dataSource.getCompressionMode();
    }

    public void setCompressionMode(CompressionMode compressionMode) {
        dataSource.setCompressionMode(compressionMode);
        triggerReload();
    }

    @Override
    public HttpsShieldMode getHttpsShieldMode() {
        HttpsShieldMode mode = dataSource.getHttpsShieldMode();
        return mode != null ? mode : HttpsShieldMode.OFF;
    }

    public void setHttpsShieldMode(HttpsShieldMode mode) {
        dataSource.setHttpsShieldMode(mode != null ? mode : HttpsShieldMode.OFF);
        triggerReload();
    }

    @Override
    public boolean getHttpsShieldMediaAdblockEnabled() {
        return dataSource.getHttpsShieldMediaAdblockEnabled();
    }

    public void setHttpsShieldMediaAdblockEnabled(boolean enabled) {
        dataSource.setHttpsShieldMediaAdblockEnabled(enabled);
        triggerReload();
    }

    @Override
    public HttpsShieldDownloadProtectionMode getHttpsShieldDownloadProtectionMode() {
        HttpsShieldDownloadProtectionMode mode = dataSource.getHttpsShieldDownloadProtectionMode();
        return mode != null ? mode : HttpsShieldDownloadProtectionMode.OFF;
    }

    public void setHttpsShieldDownloadProtectionMode(HttpsShieldDownloadProtectionMode mode) {
        dataSource.setHttpsShieldDownloadProtectionMode(
                mode != null ? mode : HttpsShieldDownloadProtectionMode.OFF);
        triggerReload();
    }

    @Override
    public String getHttpsShieldVirusTotalApiKey() {
        return HttpsShieldVirusTotalKeyResolver.trimToNull(dataSource.getHttpsShieldVirusTotalApiKey());
    }

    public void setHttpsShieldVirusTotalApiKey(String apiKey) {
        String normalized = HttpsShieldVirusTotalKeyResolver.trimToNull(apiKey);
        if (normalized == null) {
            deleteHttpsShieldVirusTotalApiKey();
            return;
        }
        dataSource.setHttpsShieldVirusTotalApiKey(normalized);
        triggerReload();
    }

    public void deleteHttpsShieldVirusTotalApiKey() {
        dataSource.deleteHttpsShieldVirusTotalApiKey();
        triggerReload();
    }

    /**
     * Returns only the effective configuration status, never the API key itself.
     */
    public Map<String, Object> getHttpsShieldVirusTotalKeyStatus() {
        HttpsShieldVirusTotalKeyResolver.Resolution resolution =
                virusTotalKeyResolver.resolve(getHttpsShieldVirusTotalApiKey());
        return Map.of(
                "configured", resolution.isConfigured(),
                "source", resolution.getSource().name());
    }

    private void triggerReload() {
        pubSubService.publish(Channels.FEATURES_IN, FeatureServiceMessage.RELOAD.name());
    }

    public boolean getDntHeaderState() {
        return dataSource.getDntHeaderState();
    }

    public void setDntHeaderState(boolean state) {
        dataSource.setDntHeaderState(state);
        triggerReload();
    }

}
