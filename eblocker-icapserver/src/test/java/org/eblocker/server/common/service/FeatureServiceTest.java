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

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.HttpsShieldMode;
import org.eblocker.server.common.pubsub.Channels;
import org.eblocker.server.common.pubsub.PubSubService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class FeatureServiceTest {

    private PubSubService pubSubService = new TestPubSubService();

    private Executor executorService = Executors.newSingleThreadExecutor();

    @Mock
    private DataSource dataSource;

    @TempDir
    Path tempDir;

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void test_noGet() throws InterruptedException {
        when(dataSource.getGoogleCaptivePortalRedirectorState()).thenReturn(true);
        when(dataSource.getHTTPRefererRemovingState()).thenReturn(true);
        when(dataSource.getWebRTCBlockingState()).thenReturn(true);

        FeatureServiceSubscriber featureServiceSubscriber = new FeatureServiceSubscriber(dataSource, pubSubService, executorService);

        // wait some time to ensure all calls have been done
        Thread.sleep(100);

        //
        // No call to get... at all
        //

        //
        // Assert that the database is called once (by the constructor)
        //
        verify(dataSource, times(1)).getGoogleCaptivePortalRedirectorState();
        verify(dataSource, times(1)).getHTTPRefererRemovingState();
        verify(dataSource, times(1)).getWebRTCBlockingState();
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void test_noChange() throws InterruptedException {
        when(dataSource.getGoogleCaptivePortalRedirectorState()).thenReturn(true);
        when(dataSource.getHTTPRefererRemovingState()).thenReturn(true);
        when(dataSource.getWebRTCBlockingState()).thenReturn(true);

        FeatureServiceSubscriber featureServiceSubscriber = new FeatureServiceSubscriber(dataSource, pubSubService, executorService);

        // wait some time to ensure all calls have been done
        Thread.sleep(100);

        //
        // Call get... several times, but w/o publishing a new value
        //
        assertTrue(featureServiceSubscriber.getGoogleCaptivePortalRedirectorState());
        assertTrue(featureServiceSubscriber.getGoogleCaptivePortalRedirectorState());
        assertTrue(featureServiceSubscriber.getGoogleCaptivePortalRedirectorState());
        assertTrue(featureServiceSubscriber.getGoogleCaptivePortalRedirectorState());
        assertTrue(featureServiceSubscriber.getGoogleCaptivePortalRedirectorState());
        assertTrue(featureServiceSubscriber.getGoogleCaptivePortalRedirectorState());

        // wait some time to ensure all calls have been done
        Thread.sleep(100);

        //
        // Assert that the database is still called only once for all flags
        //
        verify(dataSource, times(1)).getGoogleCaptivePortalRedirectorState();
        verify(dataSource, times(1)).getHTTPRefererRemovingState();
        verify(dataSource, times(1)).getWebRTCBlockingState();
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void test_ignoresNullAndEmptyMessages() throws InterruptedException {
        when(dataSource.getGoogleCaptivePortalRedirectorState()).thenReturn(true);
        when(dataSource.getHTTPRefererRemovingState()).thenReturn(true);
        when(dataSource.getWebRTCBlockingState()).thenReturn(true);

        new FeatureServiceSubscriber(dataSource, pubSubService, executorService);
        Thread.sleep(100);

        pubSubService.publish(Channels.FEATURES_IN, null);
        pubSubService.publish(Channels.FEATURES_IN, "");
        pubSubService.publish(Channels.FEATURES_IN, "   ");
        Thread.sleep(100);

        verify(dataSource, times(1)).getGoogleCaptivePortalRedirectorState();
        verify(dataSource, times(1)).getHTTPRefererRemovingState();
        verify(dataSource, times(1)).getWebRTCBlockingState();
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void test_oneChange() throws InterruptedException {
        when(dataSource.getGoogleCaptivePortalRedirectorState()).thenReturn(true);
        when(dataSource.getHTTPRefererRemovingState()).thenReturn(true);
        when(dataSource.getWebRTCBlockingState()).thenReturn(true);

        FeatureServicePublisher featureServicePublisher = new FeatureServicePublisher(dataSource, pubSubService);
        FeatureServiceSubscriber featureServiceSubscriber = new FeatureServiceSubscriber(dataSource, pubSubService, executorService);

        // wait some time to ensure all calls have been done
        Thread.sleep(100);

        //
        // Publish a new value
        //
        featureServicePublisher.setGoogleCaptivePortalRedirectorState(true);

        // wait some time to ensure all calls have been done
        Thread.sleep(100);

        //
        // Assert that the database is called twice now for all flags
        //
        verify(dataSource).setGoogleCaptivePortalRedirectorState(true);
        verify(dataSource, times(2)).getGoogleCaptivePortalRedirectorState();
        verify(dataSource, times(2)).getHTTPRefererRemovingState();
        verify(dataSource, times(2)).getWebRTCBlockingState();
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void test_httpsShieldModeDefaultsToOffAndReloadsOnPublish() throws InterruptedException {
        when(dataSource.getHttpsShieldMode()).thenReturn(null);

        FeatureServiceSubscriber featureServiceSubscriber = new FeatureServiceSubscriber(dataSource, pubSubService, executorService);
        Thread.sleep(100);
        assertEquals(HttpsShieldMode.OFF, featureServiceSubscriber.getHttpsShieldMode());

        when(dataSource.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        FeatureServicePublisher featureServicePublisher = new FeatureServicePublisher(dataSource, pubSubService);
        featureServicePublisher.setHttpsShieldMode(HttpsShieldMode.STRICT);
        Thread.sleep(100);

        verify(dataSource).setHttpsShieldMode(HttpsShieldMode.STRICT);
        assertEquals(HttpsShieldMode.STRICT, featureServiceSubscriber.getHttpsShieldMode());
        assertEquals(HttpsShieldMode.STRICT, featureServicePublisher.getHttpsShieldMode());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void test_httpsShieldMediaAdblockDefaultsToDisabledAndReloadsOnPublish() throws InterruptedException {
        when(dataSource.getHttpsShieldMediaAdblockEnabled()).thenReturn(false);

        FeatureServiceSubscriber featureServiceSubscriber = new FeatureServiceSubscriber(dataSource, pubSubService, executorService);
        Thread.sleep(100);
        assertTrue(!featureServiceSubscriber.getHttpsShieldMediaAdblockEnabled());

        when(dataSource.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        FeatureServicePublisher featureServicePublisher = new FeatureServicePublisher(dataSource, pubSubService);
        featureServicePublisher.setHttpsShieldMediaAdblockEnabled(true);
        Thread.sleep(100);

        verify(dataSource).setHttpsShieldMediaAdblockEnabled(true);
        assertTrue(featureServiceSubscriber.getHttpsShieldMediaAdblockEnabled());
        assertTrue(featureServicePublisher.getHttpsShieldMediaAdblockEnabled());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void test_httpsShieldDownloadProtectionDefaultsToOffAndReloadsOnPublish() throws InterruptedException {
        when(dataSource.getHttpsShieldDownloadProtectionMode()).thenReturn(null);

        FeatureServiceSubscriber featureServiceSubscriber = new FeatureServiceSubscriber(dataSource, pubSubService, executorService);
        Thread.sleep(100);
        assertEquals(HttpsShieldDownloadProtectionMode.OFF, featureServiceSubscriber.getHttpsShieldDownloadProtectionMode());

        when(dataSource.getHttpsShieldDownloadProtectionMode()).thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        FeatureServicePublisher featureServicePublisher = new FeatureServicePublisher(dataSource, pubSubService);
        featureServicePublisher.setHttpsShieldDownloadProtectionMode(HttpsShieldDownloadProtectionMode.STRICT);
        Thread.sleep(100);

        verify(dataSource).setHttpsShieldDownloadProtectionMode(HttpsShieldDownloadProtectionMode.STRICT);
        assertEquals(HttpsShieldDownloadProtectionMode.STRICT, featureServiceSubscriber.getHttpsShieldDownloadProtectionMode());
        assertEquals(HttpsShieldDownloadProtectionMode.STRICT, featureServicePublisher.getHttpsShieldDownloadProtectionMode());
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void test_httpsShieldVirusTotalApiKeyReloadsOnSaveAndDelete() throws InterruptedException {
        AtomicReference<String> storedKey = new AtomicReference<>();
        when(dataSource.getHttpsShieldVirusTotalApiKey()).thenAnswer(invocation -> storedKey.get());
        doAnswer(invocation -> {
            storedKey.set(invocation.getArgument(0));
            return null;
        }).when(dataSource).setHttpsShieldVirusTotalApiKey(anyString());
        doAnswer(invocation -> {
            storedKey.set(null);
            return null;
        }).when(dataSource).deleteHttpsShieldVirusTotalApiKey();

        FeatureServiceSubscriber featureServiceSubscriber = new FeatureServiceSubscriber(dataSource, pubSubService, executorService);
        FeatureServicePublisher featureServicePublisher = new FeatureServicePublisher(dataSource, pubSubService);
        Thread.sleep(100);
        assertNull(featureServiceSubscriber.getHttpsShieldVirusTotalApiKey());

        featureServicePublisher.setHttpsShieldVirusTotalApiKey("  synthetic-ui-vt-key-123456  ");
        Thread.sleep(100);

        verify(dataSource).setHttpsShieldVirusTotalApiKey("synthetic-ui-vt-key-123456");
        assertEquals("synthetic-ui-vt-key-123456", featureServicePublisher.getHttpsShieldVirusTotalApiKey());
        assertEquals("synthetic-ui-vt-key-123456", featureServiceSubscriber.getHttpsShieldVirusTotalApiKey());

        featureServicePublisher.deleteHttpsShieldVirusTotalApiKey();
        Thread.sleep(100);

        verify(dataSource).deleteHttpsShieldVirusTotalApiKey();
        assertNull(featureServicePublisher.getHttpsShieldVirusTotalApiKey());
        assertNull(featureServiceSubscriber.getHttpsShieldVirusTotalApiKey());
    }

    @Test
    public void test_httpsShieldVirusTotalKeyStatusReportsSourceWithoutExposingKey() {
        AtomicReference<String> storedKey = new AtomicReference<>();
        when(dataSource.getHttpsShieldVirusTotalApiKey()).thenAnswer(invocation -> storedKey.get());
        HttpsShieldVirusTotalKeyResolver propertyResolver = new HttpsShieldVirusTotalKeyResolver(
                key -> HttpsShieldVirusTotalKeyResolver.API_KEY_PROPERTY.equals(key)
                        ? "synthetic-property-key-123456" : null,
                key -> "synthetic-env-key-123456");
        FeatureServicePublisher publisher = new FeatureServicePublisher(dataSource, pubSubService, propertyResolver);

        Map<String, Object> fallbackStatus = publisher.getHttpsShieldVirusTotalKeyStatus();
        assertEquals(Map.of("configured", true, "source", "SYSTEM_PROPERTY"), fallbackStatus);
        assertFalse(fallbackStatus.toString().contains("synthetic-property-key-123456"));

        storedKey.set("synthetic-ui-key-123456");
        Map<String, Object> uiStatus = publisher.getHttpsShieldVirusTotalKeyStatus();
        assertEquals(Map.of("configured", true, "source", "UI"), uiStatus);
        assertFalse(uiStatus.toString().contains("synthetic-ui-key-123456"));

        storedKey.set("   ");
        HttpsShieldVirusTotalKeyResolver noneResolver = new HttpsShieldVirusTotalKeyResolver(
                key -> HttpsShieldVirusTotalKeyResolver.KEY_FILE_PROPERTY.equals(key)
                        ? tempDir.resolve("missing.key").toString() : null,
                key -> null);
        FeatureServicePublisher nonePublisher = new FeatureServicePublisher(dataSource, pubSubService, noneResolver);
        Map<String, Object> noneStatus = nonePublisher.getHttpsShieldVirusTotalKeyStatus();
        assertEquals(Map.of("configured", false, "source", "NONE"), noneStatus);
    }

}
