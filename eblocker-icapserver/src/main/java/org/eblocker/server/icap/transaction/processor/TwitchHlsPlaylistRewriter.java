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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Best-effort HLS playlist rewriter for Twitch. Only removes segments or DATERANGE
 * entries carrying explicit stitched-ad/ad-break markers and keeps normal playlists
 * byte-for-byte unchanged.
 */
final class TwitchHlsPlaylistRewriter {

    private TwitchHlsPlaylistRewriter() {
    }

    static boolean containsAdMarker(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.contains("stitched-ad")
                || lower.contains("stitched_ad")
                || lower.contains("twitch-ad")
                || lower.contains("twitch_ads")
                || lower.contains("twitch-ads")
                || lower.contains("amazon-ads")
                || lower.contains("amazon_ads")
                || lower.contains("x-com-amazon-ad")
                || lower.contains("x-tv-twitch-ad")
                || lower.contains("ad-break")
                || lower.contains("ad_break")
                || lower.contains("adbreak");
    }

    static boolean isHlsManifest(String content) {
        if (content == null) {
            return false;
        }
        String stripped = content.stripLeading();
        return stripped.regionMatches(true, 0, "#EXTM3U", 0, 7);
    }

    static String rewrite(String playlist) {
        if (playlist == null || !isHlsManifest(playlist)) {
            return playlist;
        }
        String eol = playlist.contains("\r\n") ? "\r\n" : "\n";
        String[] lines = playlist.split("\\r?\\n", -1);
        List<String> output = new ArrayList<>();
        List<String> pending = new ArrayList<>();
        boolean removedAny = false;

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                pending.add(line);
                continue;
            }
            if (trimmed.startsWith("#")) {
                if (isAdDaterange(trimmed)) {
                    removedAny = true;
                    continue;
                }
                pending.add(line);
                continue;
            }
            // Segment URI line.
            if (containsAdMarker(trimmed)) {
                removedAny = true;
                List<String> kept = new ArrayList<>();
                for (String pendingLine : pending) {
                    String pendingTrimmed = pendingLine.trim();
                    if (isDroppedSegmentTag(pendingTrimmed)) {
                        continue;
                    }
                    kept.add(pendingLine);
                }
                output.addAll(kept);
                pending.clear();
            } else {
                output.addAll(pending);
                pending.clear();
                output.add(line);
            }
        }
        output.addAll(pending);
        if (!removedAny) {
            return playlist;
        }

        List<String> cleaned = new ArrayList<>();
        String lastNonEmpty = null;
        for (String line : output) {
            String trimmed = line.trim();
            if ("#EXT-X-DISCONTINUITY".equalsIgnoreCase(trimmed)
                    && "#EXT-X-DISCONTINUITY".equalsIgnoreCase(lastNonEmpty)) {
                continue;
            }
            cleaned.add(line);
            if (!trimmed.isEmpty()) {
                lastNonEmpty = trimmed;
            }
        }
        return String.join(eol, cleaned);
    }

    private static boolean isAdDaterange(String trimmedLine) {
        return trimmedLine.regionMatches(true, 0, "#EXT-X-DATERANGE", 0, "#EXT-X-DATERANGE".length())
                && containsAdMarker(trimmedLine);
    }

    private static boolean isDroppedSegmentTag(String trimmedLine) {
        return trimmedLine.regionMatches(true, 0, "#EXTINF", 0, "#EXTINF".length())
                || trimmedLine.equalsIgnoreCase("#EXT-X-DISCONTINUITY")
                || trimmedLine.regionMatches(true, 0, "#EXT-X-PROGRAM-DATE-TIME", 0, "#EXT-X-PROGRAM-DATE-TIME".length())
                || trimmedLine.regionMatches(true, 0, "#EXT-X-BYTERANGE", 0, "#EXT-X-BYTERANGE".length())
                || trimmedLine.regionMatches(true, 0, "#EXT-X-GAP", 0, "#EXT-X-GAP".length());
    }
}
