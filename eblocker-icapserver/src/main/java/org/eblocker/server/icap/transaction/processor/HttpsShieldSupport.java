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

import io.netty.handler.codec.http.HttpHeaders;
import org.eblocker.server.common.data.WhiteListConfig;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.common.transaction.TransactionContext;
import org.eblocker.server.common.util.IpUtils;
import org.eblocker.server.common.util.UrlUtils;
import org.eblocker.server.icap.transaction.Transaction;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Shared rules for the HTTPS shield feature 1 processors.
 * <p>
 * Existing eBlocker protections (referrer/DNT/tracking-parameter removal, user-agent spoofing,
 * WebRTC blocking, content filters/surrogates and the filter lists) remain untouched. This class
 * only supplies the generic third-party resource classification and header/cookie helpers.
 */
final class HttpsShieldSupport {

    enum RequestKind {
        DOCUMENT,
        FRAME,
        SCRIPT,
        XHR_FETCH,
        OTHER
    }

    /**
     * Fingerprinting headers sent by Chromium-based browsers. Sec-CH-UA* is matched by prefix.
     * Viewport-Width and Width are legacy client hints which are still sent by some Chromium
     * versions and only serve fingerprinting today, so they are removed as well.
     */
    private static final Set<String> FINGERPRINT_HEADERS = Set.of(
            "device-memory",
            "downlink",
            "ect",
            "rtt",
            "save-data",
            "viewport-width",
            "width"
    );
    private static final String SEC_CH_UA_PREFIX = "sec-ch-ua";

    private static final String TWITCH_KPSDK_HOST = "k.twitchcdn.net";
    private static final Set<String> TWITCH_AUTH_HOSTS = Set.of("m.twitch.tv", "passport.twitch.tv");
    private static final Set<String> TWITCH_AUTH_PATHS = Set.of("/wv/auth/login", "/wv/auth/signup");
    private static final Pattern TWITCH_KPSDK_PATH = Pattern.compile(
            "^/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
                    + "/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
                    + "/(p\\.js|ips\\.js|mfc|fp|tl)$");

    /**
     * Page domain to operator-owned first-party asset hosts. Some sites serve their own
     * scripts from a separate registrable domain (for example github.com loads its modules
     * from github.githubassets.com). Browsers correctly classify such requests as
     * {@code Sec-Fetch-Site: cross-site} because the registrable domains differ, so the
     * generic third-party script blocker would otherwise break the site with a 307 block
     * response (which also lacks CORS headers and surfaces as a CORS error for modules).
     * <p>
     * Keys are page domains and also match their subdomains (for example gist.github.com).
     * Values are exact asset host names, never suffixes. To support another site's own asset
     * CDN, add one narrow page-domain to exact-asset-host entry here and cover it with tests;
     * do not add shared third-party CDNs, trackers or wildcard hosts.
     */
    private static final Map<String, Set<String>> FIRST_PARTY_ASSET_HOSTS = Map.of(
            "github.com", Set.of("github.githubassets.com")
    );

    private HttpsShieldSupport() {
    }

    static boolean isFingerprintHeader(String headerName) {
        if (headerName == null) {
            return false;
        }
        String lower = headerName.toLowerCase(Locale.ROOT);
        return lower.startsWith(SEC_CH_UA_PREFIX) || FINGERPRINT_HEADERS.contains(lower);
    }

    static boolean isCookieHeader(String headerName) {
        return headerName != null && "cookie".equalsIgnoreCase(headerName);
    }

    static boolean isSetCookieHeader(String headerName) {
        return headerName != null && "set-cookie".equalsIgnoreCase(headerName);
    }

    static boolean isExcluded(Transaction transaction, BaseURLs baseURLs) {
        if (transaction == null) {
            return true;
        }
        if (transaction.isPreview()) {
            return true;
        }
        if (Decision.PASS.equals(transaction.getDecision())) {
            return true;
        }
        PageContext pageContext = transaction.getPageContext();
        if (pageContext != null) {
            WhiteListConfig whiteListConfig = pageContext.getWhiteListConfig();
            if (whiteListConfig != null && (whiteListConfig.isAds() || whiteListConfig.isTrackers())) {
                return true;
            }
        }
        return isLocalOrInternal(transaction, baseURLs);
    }

    static boolean isLocalOrInternal(Transaction transaction, BaseURLs baseURLs) {
        if (transaction == null) {
            return true;
        }
        String url = safe(transaction::getUrl);
        if (url == null || url.isBlank()) {
            return true;
        }
        if (baseURLs != null) {
            try {
                if (baseURLs.matchesAny(url)) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // A broken base URL configuration must not break transaction processing.
            }
        }
        String targetHost = getTargetHost(transaction);
        return targetHost == null || isLocalHost(targetHost);
    }

    /**
     * Determines whether the request is reliably in a third-party context.
     * <p>
     * Sec-Fetch-Site takes precedence when present. Otherwise the registrable domains
     * (eTLD+1 via Guava's public suffix data in {@link UrlUtils#getRegistrableDomain}) of the
     * target host and referrer/Origin host are compared. Same-site and subdomains are first
     * party. If any required context is missing or malformed, {@code false} is returned so
     * that the caller fails open and does not block or strip cookies based on a guess.
     */
    static boolean isThirdParty(TransactionContext context) {
        if (context == null) {
            return false;
        }
        String targetHost = getTargetHost(context);
        if (targetHost == null || isLocalHost(targetHost)) {
            return false;
        }
        String secFetchSite = trimToNull(safe(context::getSecFetchSite));
        if (secFetchSite != null) {
            if ("cross-site".equalsIgnoreCase(secFetchSite)) {
                return true;
            }
            if ("same-origin".equalsIgnoreCase(secFetchSite)
                    || "same-site".equalsIgnoreCase(secFetchSite)
                    || "none".equalsIgnoreCase(secFetchSite)) {
                return false;
            }
            // Unknown values are treated as unclear context and fall through to referrer/Origin.
        }
        String sourceHost = getSourceHost(context);
        if (sourceHost == null || isLocalHost(sourceHost)) {
            return false;
        }
        if (!isComparableHost(targetHost) || !isComparableHost(sourceHost)) {
            return false;
        }
        try {
            if (context.isThirdParty()) {
                // Reuse the existing transaction context result once the context has been validated.
                return true;
            }
        } catch (RuntimeException ignored) {
            // Fall back to the explicit registrable-domain comparison below.
        }
        String targetDomain = UrlUtils.getRegistrableDomain(targetHost);
        String sourceDomain = UrlUtils.getRegistrableDomain(sourceHost);
        if (targetDomain == null || sourceDomain == null) {
            return false;
        }
        return !targetDomain.equalsIgnoreCase(sourceDomain);
    }

    static RequestKind classifyRequest(TransactionContext context) {
        if (context == null) {
            return RequestKind.OTHER;
        }
        String dest = trimToNull(safe(context::getSecFetchDest));
        if (dest != null) {
            switch (dest.toLowerCase(Locale.ROOT)) {
                case "document":
                    return RequestKind.DOCUMENT;
                case "iframe":
                case "frame":
                case "fencedframe":
                    return RequestKind.FRAME;
                case "script":
                    return RequestKind.SCRIPT;
                case "empty":
                    return RequestKind.XHR_FETCH;
                default:
                    return RequestKind.OTHER;
            }
        }

        String mode = trimToNull(safe(context::getSecFetchMode));
        String xRequestedWith = trimToNull(safe(context::getXRequestedWith));
        String accept = safe(context::getAccept);
        String acceptLower = accept != null ? accept.toLowerCase(Locale.ROOT) : "";
        boolean htmlAccept = acceptLower.contains("text/html") || acceptLower.contains("application/xhtml+xml");

        if ("navigate".equalsIgnoreCase(mode) || (htmlAccept && !"XMLHttpRequest".equalsIgnoreCase(xRequestedWith))) {
            // Without an explicit iframe/frame destination a legacy HTML navigation could be
            // a top-level document navigation; fail open and treat it as a document.
            return RequestKind.DOCUMENT;
        }
        if ("XMLHttpRequest".equalsIgnoreCase(xRequestedWith)) {
            return RequestKind.XHR_FETCH;
        }
        if (isJavaScriptAccept(acceptLower) || hasJavaScriptExtension(safe(context::getUrl))) {
            return RequestKind.SCRIPT;
        }
        if (acceptLower.contains("application/json")
                || acceptLower.contains("text/json")
                || acceptLower.contains("application/xml")
                || acceptLower.contains("text/xml")) {
            return RequestKind.XHR_FETCH;
        }
        if ("cors".equalsIgnoreCase(mode) || "same-origin".equalsIgnoreCase(mode)) {
            if (!isClearlyNonFetchAccept(acceptLower)) {
                return RequestKind.XHR_FETCH;
            }
        }
        return RequestKind.OTHER;
    }

    /**
     * Narrow exemption for Kasada/KPSDK requests triggered by Twitch's WebView auth portal.
     * Only script, XHR/fetch and frame requests to the exact host {@code k.twitchcdn.net}
     * for known KPSDK path/kind pairs are accepted. The Referer must be HTTPS on
     * {@code m.twitch.tv} or {@code passport.twitch.tv}, either with the full auth path
     * ({@code /wv/auth/login} or {@code /wv/auth/signup}) or as the origin-only referrer
     * {@code https://m.twitch.tv/} that Chromium sends by default for cross-origin requests.
     * A present Origin must be on the same Twitch auth host. Missing, malformed or conflicting
     * context fails closed.
     */
    static boolean isTwitchAuthKpsdkRequest(TransactionContext context) {
        if (context == null) {
            return false;
        }
        RequestKind kind = classifyRequest(context);
        if (!isTwitchKpsdkRequestKind(kind)) {
            return false;
        }
        URI target = parseHttpsUri(safe(context::getUrl));
        if (target == null
                || !TWITCH_KPSDK_HOST.equalsIgnoreCase(target.getHost())
                || !isPlausibleTwitchKpsdkPathForKind(target.getRawPath(), kind)) {
            return false;
        }
        String referrer = trimToNull(safe(context::getReferrer));
        if (referrer == null) {
            return false;
        }
        URI referrerUri = parseHttpsUri(referrer);
        if (referrerUri == null || referrerUri.getRawFragment() != null) {
            return false;
        }
        String referrerHost = lowerHost(referrerUri);
        if (referrerHost == null || !TWITCH_AUTH_HOSTS.contains(referrerHost)) {
            return false;
        }
        String referrerPath = referrerUri.getRawPath();
        boolean authPage = TWITCH_AUTH_PATHS.contains(referrerPath);
        boolean originOnly = (referrerPath == null || referrerPath.isEmpty() || "/".equals(referrerPath))
                && referrerUri.getRawQuery() == null;
        if (!authPage && !originOnly) {
            return false;
        }
        String origin = trimToNull(safe(context::getOrigin));
        if (origin != null && !"null".equalsIgnoreCase(origin)) {
            URI originUri = parseHttpsUri(origin);
            if (originUri == null || originUri.getRawQuery() != null || originUri.getRawFragment() != null) {
                return false;
            }
            String originHost = lowerHost(originUri);
            if (originHost == null || !originHost.equals(referrerHost)) {
                return false;
            }
            String originPath = originUri.getRawPath();
            if (originPath != null && !originPath.isEmpty() && !"/".equals(originPath)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Narrow exemption for scripts that a page loads from its own first-party asset host
     * listed in {@link #FIRST_PARTY_ASSET_HOSTS}. Only script requests to an exact HTTPS
     * asset host are exempt, and the page context must prove the allowed page domain:
     * a Referer and/or Origin header must be present, every present value must be a valid
     * HTTPS URL on the mapped page domain (or one of its subdomains) or exactly the asset
     * host itself (browsers report the asset host as initiator for dynamic module imports),
     * and if both are present both must match. Missing, malformed, {@code null} or
     * conflicting context fails closed. The exception only skips the third-party script
     * block; fingerprint header removal and the HTTPS shield STRICT cookie rule still apply
     * as usual.
     */
    static boolean isFirstPartyAssetScriptRequest(TransactionContext context) {
        if (context == null) {
            return false;
        }
        if (classifyRequest(context) != RequestKind.SCRIPT) {
            return false;
        }
        URI target = parseHttpsUri(safe(context::getUrl));
        if (target == null) {
            return false;
        }
        String targetHost = lowerHost(target);
        Set<String> allowedPageDomains = allowedPageDomainsForAssetHost(targetHost);
        if (allowedPageDomains.isEmpty()) {
            return false;
        }
        String referrer = trimToNull(safe(context::getReferrer));
        if (referrer != null && !isMatchingHttpsReferrer(referrer, allowedPageDomains, targetHost)) {
            return false;
        }
        String origin = trimToNull(safe(context::getOrigin));
        if (origin != null && !isMatchingHttpsOrigin(origin, allowedPageDomains, targetHost)) {
            return false;
        }
        return referrer != null || origin != null;
    }

    private static Set<String> allowedPageDomainsForAssetHost(String assetHost) {
        Set<String> allowedPageDomains = new HashSet<>();
        if (assetHost == null) {
            return allowedPageDomains;
        }
        for (Map.Entry<String, Set<String>> entry : FIRST_PARTY_ASSET_HOSTS.entrySet()) {
            if (entry.getValue().contains(assetHost)) {
                allowedPageDomains.add(entry.getKey());
            }
        }
        return allowedPageDomains;
    }

    private static boolean isMatchingHttpsReferrer(String referrer, Set<String> allowedPageDomains,
                                                    String assetHost) {
        if ("null".equalsIgnoreCase(referrer)) {
            return false;
        }
        URI referrerUri = parseHttpsUri(referrer);
        if (referrerUri == null || referrerUri.getRawFragment() != null) {
            return false;
        }
        return isAllowedAssetInitiatorHost(lowerHost(referrerUri), allowedPageDomains, assetHost);
    }

    private static boolean isMatchingHttpsOrigin(String origin, Set<String> allowedPageDomains,
                                                  String assetHost) {
        if ("null".equalsIgnoreCase(origin)) {
            return false;
        }
        URI originUri = parseHttpsUri(origin);
        if (originUri == null || originUri.getRawQuery() != null || originUri.getRawFragment() != null) {
            return false;
        }
        String path = originUri.getRawPath();
        if (path != null && !path.isEmpty() && !"/".equals(path)) {
            return false;
        }
        return isAllowedAssetInitiatorHost(lowerHost(originUri), allowedPageDomains, assetHost);
    }

    private static boolean isAllowedAssetInitiatorHost(String host, Set<String> allowedPageDomains,
                                                        String assetHost) {
        if (isHostOnAllowedPageDomain(host, allowedPageDomains)) {
            return true;
        }
        // Exact asset host only (no subdomains), for dynamic imports initiated by the asset host.
        return host != null && host.equals(assetHost);
    }

    private static boolean isHostOnAllowedPageDomain(String host, Set<String> allowedPageDomains) {
        if (host == null) {
            return false;
        }
        for (String pageDomain : allowedPageDomains) {
            if (host.equals(pageDomain) || host.endsWith("." + pageDomain)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTwitchKpsdkRequestKind(RequestKind kind) {
        return kind == RequestKind.SCRIPT
                || kind == RequestKind.XHR_FETCH
                || kind == RequestKind.FRAME;
    }

    private static boolean isPlausibleTwitchKpsdkPathForKind(String rawPath, RequestKind kind) {
        if (rawPath == null || !TWITCH_KPSDK_PATH.matcher(rawPath).matches()) {
            return false;
        }
        switch (kind) {
            case SCRIPT:
                return rawPath.endsWith("/p.js") || rawPath.endsWith("/ips.js");
            case XHR_FETCH:
                return rawPath.endsWith("/mfc") || rawPath.endsWith("/tl");
            case FRAME:
                return rawPath.endsWith("/fp");
            default:
                return false;
        }
    }

    private static String lowerHost(URI uri) {
        String host = uri.getHost();
        return host == null ? null : host.toLowerCase(Locale.ROOT);
    }

    private static URI parseHttpsUri(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getRawUserInfo() != null
                    || uri.getHost() == null
                    || uri.getHost().isBlank()) {
                return null;
            }
            int port = uri.getPort();
            if (port != -1 && port != 443) {
                return null;
            }
            return uri;
        } catch (URISyntaxException | IllegalArgumentException e) {
            return null;
        }
    }

    static boolean isMainDocumentNavigation(TransactionContext context) {
        if (context == null) {
            return false;
        }
        String dest = trimToNull(safe(context::getSecFetchDest));
        if (dest != null) {
            String lower = dest.toLowerCase(Locale.ROOT);
            if ("iframe".equals(lower) || "frame".equals(lower) || "fencedframe".equals(lower)) {
                return false;
            }
            if ("document".equals(lower)) {
                return true;
            }
            return false;
        }
        return classifyRequest(context) == RequestKind.DOCUMENT;
    }

    static boolean removeHeaders(HttpHeaders headers, Predicate<String> predicate) {
        if (headers == null) {
            return false;
        }
        List<String> namesToRemove = new ArrayList<>();
        for (String name : headers.names()) {
            if (predicate.test(name)) {
                namesToRemove.add(name);
            }
        }
        if (namesToRemove.isEmpty()) {
            return false;
        }
        for (String name : namesToRemove) {
            headers.remove(name);
        }
        return true;
    }

    static String getTargetHost(TransactionContext context) {
        if (context == null) {
            return null;
        }
        String host = hostFromUrl(safe(context::getUrl));
        if (host != null) {
            return normalizeHost(host);
        }
        try {
            String domain = context.getDomain();
            if (domain != null && !domain.isBlank()) {
                return normalizeHost(domain);
            }
        } catch (RuntimeException ignored) {
            // Malformed URL/domain: fail open.
        }
        return null;
    }

    static String getSourceHost(TransactionContext context) {
        if (context == null) {
            return null;
        }
        String referrerHostname = trimToNull(safe(context::getReferrerHostname));
        if (referrerHostname != null) {
            return normalizeHost(referrerHostname);
        }
        String referrer = trimToNull(safe(context::getReferrer));
        if (referrer != null && !"null".equalsIgnoreCase(referrer)) {
            String host = hostFromUrl(referrer);
            if (host != null) {
                return normalizeHost(host);
            }
        }
        String origin = trimToNull(safe(context::getOrigin));
        if (origin != null && !"null".equalsIgnoreCase(origin)) {
            String host = hostFromUrl(origin);
            if (host != null) {
                return normalizeHost(host);
            }
        }
        return null;
    }

    static boolean isSameSiteOrHost(String hostA, String hostB) {
        String normalizedA = normalizeHost(hostA);
        String normalizedB = normalizeHost(hostB);
        if (normalizedA == null || normalizedB == null) {
            return false;
        }
        if (normalizedA.equals(normalizedB)) {
            return true;
        }
        if (!isComparableHost(normalizedA) || !isComparableHost(normalizedB)) {
            return false;
        }
        String domainA = UrlUtils.getRegistrableDomain(normalizedA);
        String domainB = UrlUtils.getRegistrableDomain(normalizedB);
        return domainA != null && domainB != null && domainA.equalsIgnoreCase(domainB);
    }

    static boolean isLocalHost(String host) {
        if (host == null) {
            return true;
        }
        String normalized = normalizeHost(host);
        if (normalized.isEmpty()) {
            return true;
        }
        if ("localhost".equals(normalized)
                || normalized.endsWith(".localhost")
                || "local".equals(normalized)
                || normalized.endsWith(".local")) {
            return true;
        }
        if (!normalized.contains(".")) {
            // Single-label host names are only resolvable in local networks.
            return true;
        }
        return isLocalIpLiteral(normalized);
    }

    private static String hostFromUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            return UrlUtils.getHostname(url);
        } catch (RuntimeException e) {
            try {
                URI uri = URI.create(url);
                return uri.getHost();
            } catch (RuntimeException ignored) {
                return null;
            }
        }
    }

    private static String normalizeHost(String host) {
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[") && normalized.endsWith("]") && normalized.length() > 2) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static boolean isComparableHost(String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        if (IpUtils.isIPAddress(host) || host.startsWith("[") || host.contains(":")) {
            return false;
        }
        if (!host.contains(".")) {
            return false;
        }
        return UrlUtils.getRegistrableDomain(host) != null;
    }

    private static boolean isLocalIpLiteral(String host) {
        if (IpUtils.isIPAddress(host)) {
            String[] parts = host.split("\\.");
            if (parts.length == 4) {
                try {
                    int first = Integer.parseInt(parts[0]);
                    int second = Integer.parseInt(parts[1]);
                    return first == 0
                            || first == 10
                            || first == 127
                            || (first == 169 && second == 254)
                            || (first == 172 && second >= 16 && second <= 31)
                            || (first == 192 && second == 168);
                } catch (NumberFormatException ignored) {
                    return true;
                }
            }
        }
        if (host.contains(":")) {
            // IPv6 loopback, link-local (fe80::/10) and unique-local (fc00::/7) addresses.
            return "::1".equals(host)
                    || "0:0:0:0:0:0:0:1".equals(host)
                    || host.startsWith("fe80:")
                    || host.startsWith("fe9")
                    || host.startsWith("fea")
                    || host.startsWith("feb")
                    || host.startsWith("fc")
                    || host.startsWith("fd");
        }
        return false;
    }

    private static boolean isJavaScriptAccept(String acceptLower) {
        return acceptLower.contains("javascript") || acceptLower.contains("ecmascript");
    }

    private static boolean isClearlyNonFetchAccept(String acceptLower) {
        if (acceptLower.isEmpty()) {
            return false;
        }
        return acceptLower.contains("text/css")
                || acceptLower.startsWith("image/")
                || acceptLower.contains(",image/")
                || acceptLower.contains("font/")
                || acceptLower.startsWith("audio/")
                || acceptLower.startsWith("video/");
    }

    private static boolean hasJavaScriptExtension(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        String path = url;
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        int fragment = path.indexOf('#');
        if (fragment >= 0) {
            path = path.substring(0, fragment);
        }
        int scheme = path.indexOf("://");
        if (scheme >= 0) {
            int slash = path.indexOf('/', scheme + 3);
            path = slash >= 0 ? path.substring(slash) : "";
        }
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".cjs");
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private interface StringSupplier {
        String get();
    }

    private static String safe(StringSupplier supplier) {
        try {
            return supplier.get();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
