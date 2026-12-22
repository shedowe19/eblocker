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

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Conservative, tested built-in host/path rules for the experimental YouTube/Twitch
 * and same-domain media ad blocker (feature 2).
 */
final class HttpsShieldMediaSupport {

    private static final Set<String> YOUTUBE_DOMAINS = Set.of(
            "youtube.com",
            "youtube-nocookie.com",
            "youtubei.googleapis.com",
            "youtubei.googleapis.cn"
    );

    private HttpsShieldMediaSupport() {
    }

    static boolean isYouTubeHost(String host) {
        String normalized = normalizeHost(host);
        if (normalized == null) {
            return false;
        }
        for (String domain : YOUTUBE_DOMAINS) {
            if (normalized.equals(domain) || normalized.endsWith("." + domain)) {
                return true;
            }
        }
        return false;
    }

    static boolean isTwitchPlaylistHost(String host) {
        String normalized = normalizeHost(host);
        return normalized != null && (normalized.equals("ttvnw.net") || normalized.endsWith(".ttvnw.net"));
    }

    static String getPath(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(url);
            String rawPath = uri.getRawPath();
            if (rawPath != null && !rawPath.isEmpty()) {
                return rawPath;
            }
        } catch (IllegalArgumentException ignored) {
            // Fall through to a simple string-based extraction.
        }
        String withoutFragment = url;
        int hash = withoutFragment.indexOf('#');
        if (hash >= 0) {
            withoutFragment = withoutFragment.substring(0, hash);
        }
        int query = withoutFragment.indexOf('?');
        if (query >= 0) {
            withoutFragment = withoutFragment.substring(0, query);
        }
        int scheme = withoutFragment.indexOf("://");
        if (scheme >= 0) {
            int slash = withoutFragment.indexOf('/', scheme + 3);
            return slash >= 0 ? withoutFragment.substring(slash) : "/";
        }
        return withoutFragment.startsWith("/") ? withoutFragment : null;
    }

    static boolean isBlockedMediaAdRequest(String host, String path) {
        String normalizedHost = normalizeHost(host);
        if (normalizedHost == null) {
            return false;
        }
        if (isYouTubeHost(normalizedHost)) {
            return isBlockedYouTubeAdPath(path);
        }
        // Twitch telemetry/analytics endpoint; deliberately narrow to this subdomain.
        return "spade.twitch.tv".equals(normalizedHost);
    }

    static boolean isBlockedYouTubeAdPath(String path) {
        if (path == null) {
            return false;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        return matchesPathOrPrefix(lower, "/api/stats/ads")
                || matchesPathOrPrefix(lower, "/pagead")
                || matchesPathOrPrefix(lower, "/ptracking")
                || matchesPathOrPrefix(lower, "/get_midroll_info")
                || matchesPathOrPrefix(lower, "/youtubei/v1/player/ad_break");
    }

    static boolean isYouTubePlayerRequest(String host, String path) {
        if (!isYouTubeHost(host) || path == null) {
            return false;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        return "/youtubei/v1/player".equals(lower) || "/youtubei/v1/player/".equals(lower);
    }

    static boolean isTwitchPlaylistRequest(String host, String path) {
        if (!isTwitchPlaylistHost(host) || path == null) {
            return false;
        }
        return path.toLowerCase(Locale.ROOT).endsWith(".m3u8");
    }

    private static boolean matchesPathOrPrefix(String lowerPath, String base) {
        return lowerPath.equals(base) || lowerPath.startsWith(base + "/");
    }

    private static String normalizeHost(String host) {
        if (host == null) {
            return null;
        }
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.isEmpty() ? null : normalized;
    }
}
