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
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.registration.ProductFeature;
import org.eblocker.server.common.RequireFeature;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.icap.transaction.TransactionProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Best-effort response rewriting for the experimental YouTube/Twitch media ad blocker:
 * removes ad fields from YouTube player JSON and rewrites marked Twitch HLS playlists.
 * Runs after {@code DecompressProcessor} so content is available as a StringBuilder.
 */
@RequireFeature(ProductFeature.PRO)
@Singleton
public class HttpsShieldMediaAdblockResponseProcessor implements TransactionProcessor {

    private static final Logger log = LoggerFactory.getLogger(HttpsShieldMediaAdblockResponseProcessor.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final List<String> YOUTUBE_AD_FIELDS = List.of(
            "adPlacements",
            "playerAds",
            "adSlots",
            "adBreakHeartbeatParams",
            "adParams"
    );

    private final FeatureServiceSubscriber featureService;
    private final BaseURLs baseURLs;

    @Inject
    public HttpsShieldMediaAdblockResponseProcessor(FeatureServiceSubscriber featureService, BaseURLs baseURLs) {
        this.featureService = featureService;
        this.baseURLs = baseURLs;
    }

    @Override
    public boolean process(Transaction transaction) {
        if (transaction == null || transaction.isRequest()) {
            return true;
        }
        if (!featureService.getHttpsShieldMediaAdblockEnabled()) {
            return true;
        }
        if (HttpsShieldSupport.isExcluded(transaction, baseURLs)) {
            return true;
        }
        FullHttpResponse response = transaction.getResponse();
        if (response == null || !HttpResponseStatus.OK.equals(response.status())) {
            return true;
        }
        String url = transaction.getUrl();
        String host = HttpsShieldSupport.getTargetHost(transaction);
        String path = HttpsShieldMediaSupport.getPath(url);
        if (HttpsShieldMediaSupport.isYouTubePlayerRequest(host, path)
                && isJsonContentType(transaction.getContentType())) {
            rewriteYouTubePlayer(transaction);
        } else if (HttpsShieldMediaSupport.isTwitchPlaylistRequest(host, path)
                && isPlaylistContentType(transaction.getContentType())) {
            rewriteTwitchPlaylist(transaction);
        }
        return true;
    }

    private void rewriteYouTubePlayer(Transaction transaction) {
        StringBuilder content = transaction.getContent();
        if (content == null) {
            return;
        }
        // DecompressProcessor decodes bytes as ISO-8859-1. Convert back to raw bytes for
        // correct UTF-8 JSON parsing and byte-preserving text conversion afterwards.
        byte[] originalBytes = content.toString().getBytes(StandardCharsets.ISO_8859_1);
        JsonNode root;
        try {
            root = MAPPER.readTree(originalBytes);
        } catch (IOException | RuntimeException e) {
            log.debug("Ignoring non-JSON YouTube player response: {}", e.getMessage());
            return;
        }
        if (root == null || (!root.isObject() && !root.isArray())) {
            return;
        }
        if (!removeAdFields(root)) {
            return;
        }
        try {
            byte[] serialized = MAPPER.writeValueAsBytes(root);
            String rewritten = new String(serialized, StandardCharsets.ISO_8859_1);
            content.setLength(0);
            content.append(rewritten);
            transaction.setContentChanged(true);
            log.debug("Removed YouTube ad fields from player response for {}", transaction.getUrl());
        } catch (IOException e) {
            log.debug("Could not serialize YouTube player response: {}", e.getMessage());
        }
    }

    private static boolean removeAdFields(JsonNode node) {
        boolean changed = false;
        if (node.isObject()) {
            ObjectNode objectNode = (ObjectNode) node;
            for (String adField : YOUTUBE_AD_FIELDS) {
                if (objectNode.has(adField)) {
                    objectNode.remove(adField);
                    changed = true;
                }
            }
            Iterator<JsonNode> children = objectNode.elements();
            while (children.hasNext()) {
                changed |= removeAdFields(children.next());
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                changed |= removeAdFields(child);
            }
        }
        return changed;
    }

    private void rewriteTwitchPlaylist(Transaction transaction) {
        StringBuilder content = transaction.getContent();
        if (content == null) {
            return;
        }
        String original = content.toString();
        if (!TwitchHlsPlaylistRewriter.isHlsManifest(original)) {
            return;
        }
        String rewritten = TwitchHlsPlaylistRewriter.rewrite(original);
        if (rewritten == null || rewritten.equals(original)) {
            return;
        }
        content.setLength(0);
        content.append(rewritten);
        transaction.setContentChanged(true);
        log.debug("Removed stitched ad entries from Twitch HLS playlist for {}", transaction.getUrl());
    }

    private static boolean isJsonContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return true;
        }
        String lower = contentType.toLowerCase(Locale.ROOT);
        return lower.contains("json");
    }

    private static boolean isPlaylistContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return true;
        }
        String lower = contentType.toLowerCase(Locale.ROOT);
        if (lower.contains("mpegurl") || lower.contains("m3u8") || lower.contains("playlist")) {
            return true;
        }
        if (lower.contains("text/html") || lower.contains("json") || lower.contains("javascript")
                || lower.contains("image/") || lower.contains("video/")) {
            return false;
        }
        return lower.contains("text/plain") || lower.contains("octet-stream");
    }
}
