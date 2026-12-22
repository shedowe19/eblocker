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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.WhiteListConfig;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HttpsShieldMediaAdblockResponseProcessorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private FeatureServiceSubscriber featureService;
    private BaseURLs baseURLs;
    private HttpsShieldMediaAdblockResponseProcessor processor;

    @BeforeEach
    public void setUp() {
        featureService = mock(FeatureServiceSubscriber.class);
        baseURLs = mock(BaseURLs.class);
        when(baseURLs.matchesAny(anyString())).thenReturn(false);
        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        processor = new HttpsShieldMediaAdblockResponseProcessor(featureService, baseURLs);
    }

    @Test
    public void removesYouTubeAdFieldsAndPreservesPlaybackFieldsOnWebVariant() throws Exception {
        String json = "{"
                + "\"responseContext\":{\"serviceTrackingParams\":[]},"
                + "\"playabilityStatus\":{\"status\":\"OK\",\"playableInEmbed\":true},"
                + "\"streamingData\":{\"expiresInSeconds\":\"21540\",\"formats\":[{\"itag\":18,\"url\":\"https://example/videoplayback\"}],\"adaptiveFormats\":[{\"itag\":137}]},"
                + "\"videoDetails\":{\"videoId\":\"abc123\",\"title\":\"Gr\\u00fc\\u00dfe \\ud83c\\udfac\",\"lengthSeconds\":\"212\"},"
                + "\"adPlacements\":[{\"adPlacementRenderer\":{\"config\":{\"adSlotMetadata\":{\"slotId\":\"1\"}}}}],"
                + "\"playerAds\":[{\"playerLegacyDesktopWatchAdsRenderer\":{\"adParams\":{\"adQueryParams\":\"x\"}}}],"
                + "\"adSlots\":[{\"adSlotRenderer\":{}}],"
                + "\"adBreakHeartbeatParams\":\"heartbeat\","
                + "\"adParams\":{\"foo\":\"bar\"},"
                + "\"captions\":{\"playerCaptionsTracklistRenderer\":{\"captionTracks\":[]}}"
                + "}";
        Transaction tx = responseTransaction("https://www.youtube.com/youtubei/v1/player?key=x",
                "application/json; charset=UTF-8", json, 200);

        assertTrue(processor.process(tx));

        verify(tx).setContentChanged(true);
        JsonNode root = parseTransactionJson(tx);
        assertFalse(root.has("adPlacements"));
        assertFalse(root.has("playerAds"));
        assertFalse(root.has("adSlots"));
        assertFalse(root.has("adBreakHeartbeatParams"));
        assertFalse(root.has("adParams"));
        assertEquals("OK", root.path("playabilityStatus").path("status").asText());
        assertEquals(1, root.path("streamingData").path("formats").size());
        assertEquals(1, root.path("streamingData").path("adaptiveFormats").size());
        assertEquals("Grüße 🎬", root.path("videoDetails").path("title").asText());
        assertEquals("abc123", root.path("videoDetails").path("videoId").asText());
        assertTrue(root.has("captions"));
    }

    @Test
    public void removesNestedYouTubeAdFieldsInTvAndAppVariants() throws Exception {
        String json = "{"
                + "\"playerResponse\":{"
                + "\"adPlacements\":[{\"a\":1}],\"playerAds\":[{\"b\":2}],"
                + "\"streamingData\":{\"formats\":[{\"itag\":18}]},"
                + "\"videoDetails\":{\"videoId\":\"tv1\",\"title\":\"TV\"},"
                + "\"playabilityStatus\":{\"status\":\"OK\"}},"
                + "\"adParams\":\"root\","
                + "\"contents\":[{\"adSlots\":[{\"x\":1}],\"keep\":\"yes\"}],"
                + "\"nested\":{\"deep\":{\"adBreakHeartbeatParams\":\"h\",\"keep\":\"ok\"}}"
                + "}";
        Transaction tx = responseTransaction("https://m.youtube.com/youtubei/v1/player",
                "application/json", json, 200);

        assertTrue(processor.process(tx));

        verify(tx).setContentChanged(true);
        JsonNode root = parseTransactionJson(tx);
        assertFalse(root.has("adParams"));
        JsonNode playerResponse = root.path("playerResponse");
        assertFalse(playerResponse.has("adPlacements"));
        assertFalse(playerResponse.has("playerAds"));
        assertEquals("OK", playerResponse.path("playabilityStatus").path("status").asText());
        assertEquals("TV", playerResponse.path("videoDetails").path("title").asText());
        assertEquals("yes", root.path("contents").get(0).path("keep").asText());
        assertFalse(root.path("contents").get(0).has("adSlots"));
        assertEquals("ok", root.path("nested").path("deep").path("keep").asText());
        assertFalse(root.path("nested").path("deep").has("adBreakHeartbeatParams"));
    }

    @Test
    public void handlesAllSupportedYouTubeHosts() {
        for (String host : new String[]{ "www.youtube.com", "m.youtube.com", "music.youtube.com",
                "www.youtube-nocookie.com", "youtubei.googleapis.com" }) {
            String json = "{\"adPlacements\":[],\"videoDetails\":{\"videoId\":\"x\"}}";
            Transaction tx = responseTransaction("https://" + host + "/youtubei/v1/player",
                    "application/json", json, 200);
            assertTrue(processor.process(tx));
            verify(tx).setContentChanged(true);
        }
    }

    @Test
    public void leavesPlayerJsonWithoutAdsOrWithBrokenJsonUnchanged() {
        String noAds = "{\"streamingData\":{\"formats\":[]},\"videoDetails\":{\"videoId\":\"x\"}}";
        Transaction noAdsTx = responseTransaction("https://www.youtube.com/youtubei/v1/player",
                "application/json", noAds, 200);
        assertTrue(processor.process(noAdsTx));
        assertEquals(noAds, noAdsTx.getContent().toString());
        verify(noAdsTx, never()).setContentChanged(anyBoolean());

        String broken = "{\"adPlacements\":[";
        Transaction brokenTx = responseTransaction("https://www.youtube.com/youtubei/v1/player",
                "application/json", broken, 200);
        assertTrue(processor.process(brokenTx));
        assertEquals(broken, brokenTx.getContent().toString());
        verify(brokenTx, never()).setContentChanged(anyBoolean());
    }

    @Test
    public void skipsDisabledWrongUrlStatusContentTypeOrExcludedTransactions() {
        String json = "{\"adPlacements\":[{\"x\":1}],\"videoDetails\":{\"videoId\":\"x\"}}";

        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(false);
        Transaction disabled = responseTransaction("https://www.youtube.com/youtubei/v1/player",
                "application/json", json, 200);
        assertTrue(processor.process(disabled));
        assertEquals(json, disabled.getContent().toString());

        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        for (Transaction tx : new Transaction[]{
                responseTransaction("https://www.youtube.com/youtubei/v1/next", "application/json", json, 200),
                responseTransaction("https://www.youtube.com/watch", "text/html", json, 200),
                responseTransaction("https://www.youtube.com/youtubei/v1/player", "text/html", json, 200),
                responseTransaction("https://www.youtube.com/youtubei/v1/player", "application/json", json, 204)
        }) {
            assertTrue(processor.process(tx));
            assertEquals(json, tx.getContent().toString());
            verify(tx, never()).setContentChanged(anyBoolean());
        }

        Transaction preview = responseTransaction("https://www.youtube.com/youtubei/v1/player",
                "application/json", json, 200);
        when(preview.isPreview()).thenReturn(true);
        assertTrue(processor.process(preview));
        assertEquals(json, preview.getContent().toString());

        Transaction pass = responseTransaction("https://www.youtube.com/youtubei/v1/player",
                "application/json", json, 200);
        when(pass.getDecision()).thenReturn(Decision.PASS);
        assertTrue(processor.process(pass));

        PageContext pageContext = mock(PageContext.class);
        when(pageContext.getWhiteListConfig()).thenReturn(new WhiteListConfig(false, true));
        Transaction whitelisted = responseTransaction("https://www.youtube.com/youtubei/v1/player",
                "application/json", json, 200);
        when(whitelisted.getPageContext()).thenReturn(pageContext);
        assertTrue(processor.process(whitelisted));
        verify(whitelisted, never()).setContentChanged(anyBoolean());
    }

    @Test
    public void rewritesMarkedTwitchHlsPlaylistAndPreservesLiveContent() {
        String playlist = "#EXTM3U\n"
                + "#EXT-X-VERSION:3\n"
                + "#EXT-X-TARGETDURATION:6\n"
                + "#EXTINF:6.000,\n"
                + "https://video-weaver.abc.ttvnw.net/v1/segment/live-1.ts\n"
                + "#EXT-X-DISCONTINUITY\n"
                + "#EXTINF:6.000,\n"
                + "https://video-weaver.abc.ttvnw.net/v1/segment/stitched-ad-1.ts\n"
                + "#EXT-X-DISCONTINUITY\n"
                + "#EXTINF:6.000,\n"
                + "https://video-weaver.abc.ttvnw.net/v1/segment/live-2.ts\n"
                + "#EXT-X-DATERANGE:ID=\"stitched-ad-1\",CLASS=\"twitch-stitched-ad\"\n"
                + "#EXT-X-ENDLIST\n";
        Transaction tx = responseTransaction("https://video-weaver.abc.ttvnw.net/v1/playlist/abc.m3u8",
                "application/vnd.apple.mpegurl", playlist, 200);

        assertTrue(processor.process(tx));

        verify(tx).setContentChanged(true);
        String rewritten = tx.getContent().toString();
        assertFalse(rewritten.contains("stitched-ad"));
        assertTrue(rewritten.contains("live-1.ts"));
        assertTrue(rewritten.contains("live-2.ts"));
        assertEquals(2, countOccurrences(rewritten, "#EXTINF"));
        assertEquals(1, countOccurrences(rewritten, "#EXT-X-DISCONTINUITY"));
        assertTrue(rewritten.endsWith("#EXT-X-ENDLIST\n"));
    }

    @Test
    public void leavesNormalPlaylistAndOtherHostsOrContentTypesUnchanged() {
        String normal = "#EXTM3U\n#EXTINF:6.0,\nhttps://video-weaver.abc.ttvnw.net/v1/segment/1.ts\n";
        Transaction normalTx = responseTransaction("https://video-weaver.abc.ttvnw.net/v1/playlist/abc.m3u8",
                "application/vnd.apple.mpegurl", normal, 200);
        assertTrue(processor.process(normalTx));
        assertEquals(normal, normalTx.getContent().toString());
        verify(normalTx, never()).setContentChanged(anyBoolean());

        String adPlaylist = "#EXTM3U\n#EXTINF:6.0,\nstitched-ad.ts\n";
        for (Transaction tx : new Transaction[]{
                responseTransaction("https://example.com/v1/playlist/abc.m3u8",
                        "application/vnd.apple.mpegurl", adPlaylist, 200),
                responseTransaction("https://video-weaver.abc.ttvnw.net/v1/segment/abc.ts",
                        "application/vnd.apple.mpegurl", adPlaylist, 200),
                responseTransaction("https://video-weaver.abc.ttvnw.net/v1/playlist/abc.m3u8",
                        "text/html", adPlaylist, 200),
                responseTransaction("https://video-weaver.abc.ttvnw.net/v1/playlist/abc.m3u8",
                        "application/vnd.apple.mpegurl", "not an HLS playlist with stitched-ad.ts", 200)
        }) {
            assertTrue(processor.process(tx));
            verify(tx, never()).setContentChanged(anyBoolean());
        }
    }

    @Test
    public void ignoresRequestTransactionAndMissingContent() {
        Transaction request = mock(Transaction.class);
        when(request.isRequest()).thenReturn(true);
        assertTrue(processor.process(request));

        Transaction noContent = responseTransaction("https://www.youtube.com/youtubei/v1/player",
                "application/json", "{}", 200);
        when(noContent.getContent()).thenReturn(null);
        assertTrue(processor.process(noContent));
        verify(noContent, never()).setContentChanged(anyBoolean());
    }

    private Transaction responseTransaction(String url, String contentType, String body, int status) {
        StringBuilder content = new StringBuilder(body);
        Transaction tx = mock(Transaction.class);
        when(tx.isRequest()).thenReturn(false);
        when(tx.isResponse()).thenReturn(true);
        when(tx.getUrl()).thenReturn(url);
        when(tx.getContentType()).thenReturn(contentType);
        when(tx.getContent()).thenReturn(content);
        when(tx.getResponse()).thenReturn(new DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                status == 200 ? HttpResponseStatus.OK : HttpResponseStatus.NO_CONTENT));
        // Expose content for assertions even after processor replaces it in-place.
        when(tx.getContent()).thenReturn(content);
        return tx;
    }

    private JsonNode parseTransactionJson(Transaction tx) throws Exception {
        byte[] bytes = tx.getContent().toString().getBytes(StandardCharsets.ISO_8859_1);
        return MAPPER.readTree(bytes);
    }

    private int countOccurrences(String value, String token) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(token, index)) >= 0) {
            count++;
            index += token.length();
        }
        return count;
    }
}
