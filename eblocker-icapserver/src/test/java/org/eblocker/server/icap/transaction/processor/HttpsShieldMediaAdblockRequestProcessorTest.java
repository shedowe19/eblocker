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
package org.eblocker.server.icap.transaction.processor;

import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.WhiteListConfig;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HttpsShieldMediaAdblockRequestProcessorTest {

    private FeatureServiceSubscriber featureService;
    private BaseURLs baseURLs;
    private HttpsShieldMediaAdblockRequestProcessor processor;

    @BeforeEach
    public void setUp() {
        featureService = mock(FeatureServiceSubscriber.class);
        baseURLs = mock(BaseURLs.class);
        when(baseURLs.matchesAny(anyString())).thenReturn(false);
        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(false);
        processor = new HttpsShieldMediaAdblockRequestProcessor(featureService, baseURLs);
    }

    @Test
    public void disabledDoesNotBlock() {
        Transaction tx = transaction("https://www.youtube.com/api/stats/ads");

        assertTrue(processor.process(tx));
        verify(tx, never()).block();
    }

    @Test
    public void blocksKnownYouTubeAdAndTrackingEndpointsIncludingSubdomainsAndQuery() {
        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        String[] urls = new String[]{
                "https://www.youtube.com/api/stats/ads?video_id=abc",
                "https://m.youtube.com/pagead/adview?id=1",
                "https://music.youtube.com/ptracking?video_id=abc",
                "https://www.youtube.com/get_midroll_info?params=x",
                "https://youtubei.googleapis.com/youtubei/v1/player/ad_break?key=x",
                "https://www.youtube-nocookie.com/youtubei/v1/player/ad_break",
                "https://sub.youtube.com/pagead/js/adsbygoogle.js"
        };
        for (String url : urls) {
            Transaction tx = transaction(url);
            assertFalse(processor.process(tx), "should block " + url);
            verify(tx).block();
        }
    }

    @Test
    public void blocksTwitchSpadeTelemetrySubdomain() {
        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        Transaction tx = transaction("https://spade.twitch.tv/events");

        assertFalse(processor.process(tx));
        verify(tx).block();
    }

    @Test
    public void doesNotBlockNormalYouTubeOrTwitchPathsOrLookalikeHosts() {
        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        String[] allowedUrls = new String[]{
                "https://www.youtube.com/watch?v=abc",
                "https://www.youtube.com/youtubei/v1/player",
                "https://www.youtube.com/youtubei/v1/next",
                "https://www.youtube.com/videoplayback?id=1",
                "https://www.youtube.com/api/stats/watchtime",
                "https://www.youtube.com/api/stats/adsense",
                "https://www.youtube.com/s/player/abc/base.js",
                "https://www.twitch.tv/",
                "https://usher.ttvnw.net/api/channel/hls/test.m3u8",
                "https://video-weaver.abc.ttvnw.net/v1/playlist/test.m3u8",
                "https://youtube.com.evil.example/api/stats/ads",
                "https://notyoutube.com/api/stats/ads"
        };
        for (String url : allowedUrls) {
            Transaction tx = transaction(url);
            assertTrue(processor.process(tx), "should allow " + url);
            verify(tx, never()).block();
        }
    }

    @Test
    public void excludesPreviewIgnoredLocalAndInternalTransactions() {
        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        String url = "https://www.youtube.com/api/stats/ads";

        Transaction preview = transaction(url);
        when(preview.isPreview()).thenReturn(true);
        assertTrue(processor.process(preview));
        verify(preview, never()).block();

        Transaction pass = transaction(url);
        when(pass.getDecision()).thenReturn(Decision.PASS);
        assertTrue(processor.process(pass));
        verify(pass, never()).block();

        PageContext pageContext = mock(PageContext.class);
        when(pageContext.getWhiteListConfig()).thenReturn(new WhiteListConfig(true, false));
        Transaction whitelisted = transaction(url);
        when(whitelisted.getPageContext()).thenReturn(pageContext);
        assertTrue(processor.process(whitelisted));
        verify(whitelisted, never()).block();

        Transaction internal = transaction("http://192.168.3.10:3443/api/stats/ads");
        when(baseURLs.matchesAny("http://192.168.3.10:3443/api/stats/ads")).thenReturn(true);
        assertTrue(processor.process(internal));
        verify(internal, never()).block();

        Transaction local = transaction("http://localhost/api/stats/ads");
        assertTrue(processor.process(local));
        verify(local, never()).block();
    }

    @Test
    public void ignoresResponseTransactionsAndMissingRequest() {
        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        Transaction responseTx = transaction("https://www.youtube.com/api/stats/ads");
        when(responseTx.isResponse()).thenReturn(true);
        assertTrue(processor.process(responseTx));
        verify(responseTx, never()).block();

        Transaction noRequest = transaction("https://www.youtube.com/api/stats/ads");
        when(noRequest.getRequest()).thenReturn(null);
        assertTrue(processor.process(noRequest));
        verify(noRequest, never()).block();
    }

    private Transaction transaction(String url) {
        FullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, url);
        Transaction tx = mock(Transaction.class);
        when(tx.isResponse()).thenReturn(false);
        when(tx.isRequest()).thenReturn(true);
        when(tx.getUrl()).thenReturn(url);
        when(tx.getRequest()).thenReturn(request);
        return tx;
    }
}
