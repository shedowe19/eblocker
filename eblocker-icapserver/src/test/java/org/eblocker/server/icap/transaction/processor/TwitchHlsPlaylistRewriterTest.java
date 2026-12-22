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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TwitchHlsPlaylistRewriterTest {

    @Test
    public void leavesNormalPlaylistByteForByteUnchanged() {
        String playlist = "#EXTM3U\n"
                + "#EXT-X-VERSION:3\n"
                + "#EXT-X-TARGETDURATION:6\n"
                + "#EXTINF:6.000,\n"
                + "https://video-weaver.abc.ttvnw.net/v1/segment/1.ts\n"
                + "#EXTINF:6.000,\n"
                + "segment/2.ts\n"
                + "#EXT-X-DISCONTINUITY\n"
                + "#EXTINF:6.000,\n"
                + "https://video-weaver.abc.ttvnw.net/v1/segment/3.ts\n"
                + "#EXT-X-ENDLIST\n";

        String rewritten = TwitchHlsPlaylistRewriter.rewrite(playlist);

        assertEquals(playlist, rewritten);
    }

    @Test
    public void removesAdSegmentsAndDaterangeWhileKeepingLiveSegmentsAndConsistentTags() {
        String playlist = "#EXTM3U\n"
                + "#EXT-X-VERSION:3\n"
                + "#EXT-X-TARGETDURATION:6\n"
                + "#EXTINF:6.000,\n"
                + "https://video-weaver.abc.ttvnw.net/v1/segment/live-1.ts\n"
                + "#EXT-X-DISCONTINUITY\n"
                + "#EXTINF:6.000,\n"
                + "https://video-weaver.abc.ttvnw.net/v1/segment/stitched-ad-1.ts\n"
                + "#EXTINF:6.000,\n"
                + "stitched-ad-2.ts\n"
                + "#EXT-X-DISCONTINUITY\n"
                + "#EXTINF:6.000,\n"
                + "segment/live-2.ts\n"
                + "#EXT-X-DATERANGE:ID=\"stitched-ad-abc\",START-DATE=\"2026-01-01T00:00:00Z\",DURATION=12.0,CLASS=\"twitch-stitched-ad\"\n"
                + "#EXT-X-DATERANGE:ID=\"live-range\",START-DATE=\"2026-01-01T00:00:12Z\",DURATION=6.0,CLASS=\"twitch-live\"\n"
                + "#EXT-X-ENDLIST\n";

        String rewritten = TwitchHlsPlaylistRewriter.rewrite(playlist);

        String expected = "#EXTM3U\n"
                + "#EXT-X-VERSION:3\n"
                + "#EXT-X-TARGETDURATION:6\n"
                + "#EXTINF:6.000,\n"
                + "https://video-weaver.abc.ttvnw.net/v1/segment/live-1.ts\n"
                + "#EXT-X-DISCONTINUITY\n"
                + "#EXTINF:6.000,\n"
                + "segment/live-2.ts\n"
                + "#EXT-X-DATERANGE:ID=\"live-range\",START-DATE=\"2026-01-01T00:00:12Z\",DURATION=6.0,CLASS=\"twitch-live\"\n"
                + "#EXT-X-ENDLIST\n";
        assertEquals(expected, rewritten);
        assertFalse(rewritten.toLowerCase().contains("stitched-ad"));
        assertTrue(rewritten.contains("segment/live-2.ts"));
        // Every EXTINF is followed by a segment URI.
        String[] lines = rewritten.split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith("#EXTINF")) {
                assertTrue(i + 1 < lines.length && !lines[i + 1].startsWith("#"), "EXTINF must be followed by a URI");
            }
        }
        // No consecutive discontinuities.
        assertFalse(rewritten.contains("#EXT-X-DISCONTINUITY\n#EXT-X-DISCONTINUITY"));
    }

    @Test
    public void preservesCrlfLineEndingsAndOnlyRemovesMarkedDaterange() {
        String playlist = "#EXTM3U\r\n"
                + "#EXT-X-DATERANGE:CLASS=\"twitch-stitched-ad\",ID=\"stitched-ad-1\"\r\n"
                + "#EXTINF:6.0,\r\n"
                + "live/segment.ts\r\n";

        String rewritten = TwitchHlsPlaylistRewriter.rewrite(playlist);

        assertEquals("#EXTM3U\r\n#EXTINF:6.0,\r\nlive/segment.ts\r\n", rewritten);
    }

    @Test
    public void doesNotRewriteNonManifestOrUnmarkedContent() {
        assertEquals("not a playlist", TwitchHlsPlaylistRewriter.rewrite("not a playlist"));
        String markedButNotManifest = "#EXTINF:6.0,\nstitched-ad.ts\n";
        assertEquals(markedButNotManifest, TwitchHlsPlaylistRewriter.rewrite(markedButNotManifest));
    }
}
