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

import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.netty.handler.codec.http.HttpHeaders;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.common.transaction.ImmutableTransactionContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HttpsShieldSupportTest {

    @Test
    public void thirdPartyUsesSecFetchSiteWithPrecedence() {
        assertTrue(HttpsShieldSupport.isThirdParty(context("https://tracker.net/a.js", null, null, "script", "cross-site", null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://example.com/a.js", null, "https://other.net/", "script", "same-site", null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://example.com/a.js", null, "https://other.net/", "script", "same-origin", null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://example.com/a.js", null, "https://other.net/", "script", "none", null, null)));
    }

    @Test
    public void unknownSecFetchSiteFallsBackToReferrerAndFailsOpenWithoutIt() {
        assertTrue(HttpsShieldSupport.isThirdParty(context("https://tracker.net/a.js", "https://news.example.com/", null, "script", "weird", null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://tracker.net/a.js", null, null, "script", "weird", null, null)));
    }

    @Test
    public void thirdPartyComparesRegistrableDomainsIncludingSubdomainsAndCoUk() {
        assertTrue(HttpsShieldSupport.isThirdParty(context("https://tracker.net/lib.js", "https://news.example.com/", null, "script", null, null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://api.example.com/lib.js", "https://www.example.com/", null, "script", null, null, null)));
        assertTrue(HttpsShieldSupport.isThirdParty(context("https://cdn.other.co.uk/lib.js", "https://www.news.co.uk/", null, "script", null, null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://cdn.news.co.uk/lib.js", "https://www.news.co.uk/", null, "script", null, null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://news.co.uk/lib.js", "https://news.co.uk/", null, "script", null, null, null)));
    }

    @Test
    public void thirdPartyUsesOriginWhenReferrerIsMissing() {
        assertTrue(HttpsShieldSupport.isThirdParty(context("https://tracker.net/lib.js", null, null, "script", null, "https://news.example.com", null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://cdn.example.com/lib.js", null, null, "script", null, "https://www.example.com", null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://tracker.net/lib.js", null, null, "script", null, "null", null)));
    }

    @Test
    public void missingOrMalformedContextFailsOpen() {
        assertFalse(HttpsShieldSupport.isThirdParty(null));
        assertFalse(HttpsShieldSupport.isThirdParty(context(null, "https://news.example.com/", null, "script", null, null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("not-a-url", "https://news.example.com/", null, "script", null, null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://tracker.net/lib.js", null, null, "script", null, null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("https://93.184.216.34/lib.js", "https://news.example.com/", null, "script", null, null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("http://localhost/lib.js", "https://news.example.com/", null, "script", null, null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("http://127.0.0.1/lib.js", "https://news.example.com/", null, "script", null, null, null)));
        assertFalse(HttpsShieldSupport.isThirdParty(context("http://192.168.1.20/lib.js", "https://news.example.com/", null, "script", null, null, null)));
    }

    @Test
    public void detectsLocalHostsAndPublicHosts() {
        assertTrue(HttpsShieldSupport.isLocalHost("localhost"));
        assertTrue(HttpsShieldSupport.isLocalHost("foo.localhost"));
        assertTrue(HttpsShieldSupport.isLocalHost("printer.local"));
        assertTrue(HttpsShieldSupport.isLocalHost("intranet"));
        assertTrue(HttpsShieldSupport.isLocalHost("127.0.0.1"));
        assertTrue(HttpsShieldSupport.isLocalHost("10.1.2.3"));
        assertTrue(HttpsShieldSupport.isLocalHost("172.16.0.1"));
        assertTrue(HttpsShieldSupport.isLocalHost("172.31.255.254"));
        assertTrue(HttpsShieldSupport.isLocalHost("192.168.0.1"));
        assertTrue(HttpsShieldSupport.isLocalHost("169.254.1.1"));
        assertTrue(HttpsShieldSupport.isLocalHost("::1"));
        assertTrue(HttpsShieldSupport.isLocalHost("fe80::1"));
        assertTrue(HttpsShieldSupport.isLocalHost("fd00::1"));
        assertFalse(HttpsShieldSupport.isLocalHost("8.8.8.8"));
        assertFalse(HttpsShieldSupport.isLocalHost("example.com"));
    }

    @Test
    public void classifiesRequestKindsAndMainDocumentNavigations() {
        assertKindAndDocument(HttpsShieldSupport.RequestKind.SCRIPT, false, "https://x.net/a",
                "script", null, null, null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.FRAME, false, "https://x.net/a",
                "iframe", null, null, null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.FRAME, false, "https://x.net/a",
                "frame", null, null, null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.FRAME, false, "https://x.net/a",
                "fencedframe", null, null, null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.XHR_FETCH, false, "https://x.net/api",
                "empty", null, null, null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.DOCUMENT, true, "https://x.net/",
                null, "text/html,application/xhtml+xml", null, null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.DOCUMENT, true, "https://x.net/",
                null, null, "navigate", null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.XHR_FETCH, false, "https://x.net/api",
                null, "application/json", null, null, "XMLHttpRequest");
        assertKindAndDocument(HttpsShieldSupport.RequestKind.SCRIPT, false, "https://x.net/static/app.js?v=1",
                null, "*/*", null, "https://news.example.com/", null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.SCRIPT, false, "https://x.net/loader",
                null, "application/javascript", null, null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.DOCUMENT, true, "https://x.net/static/app.js",
                null, "text/html", null, null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.OTHER, false, "https://x.net/image.png",
                null, "image/png", null, null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.XHR_FETCH, false, "https://x.net/api",
                null, "*/*", "cors", null, null);
        assertKindAndDocument(HttpsShieldSupport.RequestKind.OTHER, false, "https://x.net/style.css",
                null, "text/css", "cors", null, null);
    }

    private void assertKindAndDocument(HttpsShieldSupport.RequestKind expectedKind,
                                       boolean expectedDocument,
                                       String url,
                                       String dest,
                                       String accept,
                                       String secFetchMode,
                                       String referrer,
                                       String xrw) {
        ImmutableTransactionContext context = new ImmutableTransactionContext(
                null, url, referrer, null, null, accept, Decision.NO_DECISION, null, false,
                dest, null, secFetchMode, null, "GET", xrw);
        org.junit.jupiter.api.Assertions.assertEquals(expectedKind, HttpsShieldSupport.classifyRequest(context));
        org.junit.jupiter.api.Assertions.assertEquals(expectedDocument, HttpsShieldSupport.isMainDocumentNavigation(context));
    }

    @Test
    public void allowsOnlyTwitchAuthKpsdkRequestsInAuthContext() {
        String base = "https://k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/";
        String pjs = base + "p.js";
        String mfc = base + "mfc";
        String fp = base + "fp";

        // Real Chromium cross-origin default referrer policy: only the origin (path "/") is sent.
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://m.twitch.tv/", null,
                        "script", "cross-site", null, "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(mfc, "https://m.twitch.tv/", null,
                        "empty", "cross-site", "https://m.twitch.tv", "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(fp + "?x-kpsdk-v=j-1.2.1124", "https://m.twitch.tv/", null,
                        "iframe", "cross-site", null, "*/*")));

        // Full auth portal URLs (query allowed) and the passport auth host.
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://m.twitch.tv/wv/auth/login?sid=abc", null,
                        "script", "cross-site", "https://m.twitch.tv", "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://m.twitch.tv/wv/auth/signup?sid=abc", null,
                        "script", "cross-site", null, "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(mfc, "https://m.twitch.tv/wv/auth/login?sid=abc", null,
                        "empty", "cross-site", null, "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(fp + "?x-kpsdk-v=j-1.2.1124", "https://m.twitch.tv/wv/auth/signup?sid=abc", null,
                        "iframe", "cross-site", null, "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://passport.twitch.tv/wv/auth/login?sid=abc", null,
                        "script", "cross-site", "https://passport.twitch.tv", "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://passport.twitch.tv/", null,
                        "script", "cross-site", "https://passport.twitch.tv", "*/*")));

        // Remaining KPSDK follow-up paths and case/port handling.
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(base + "ips.js?x=1", "https://m.twitch.tv/", null,
                        "script", "cross-site", null, "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(base + "tl", "https://m.twitch.tv/", null,
                        "empty", "cross-site", null, "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context("https://K.TWITCHCDN.NET/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js",
                        "HTTPS://M.TWITCH.TV/wv/auth/login", null,
                        "script", "cross-site", "https://m.twitch.tv:443", "*/*")));
        assertTrue(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(fp + "?x-kpsdk-v=j-1.2.1124", "https://M.TWITCH.TV/", null,
                        "iframe", "cross-site", "https://m.twitch.tv:443", "*/*")));
    }

    @Test
    public void twitchAuthKpsdkRequestRejectsWrongHostPathAndContext() {
        String base = "https://k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/";
        String pjs = base + "p.js";
        String mfc = base + "mfc";
        String fp = base + "fp";
        String loginReferrer = "https://m.twitch.tv/wv/auth/login?sid=abc";

        // Wrong target hosts, subdomains, suffixes and userinfo tricks.
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context("https://sub.k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js", loginReferrer, null,
                        "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context("https://k.twitchcdn.net.evil.example/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js", loginReferrer, null,
                        "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context("https://k.twitchcdn.net@evil.example/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js", loginReferrer, null,
                        "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context("https://evil.example@k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js", loginReferrer, null,
                        "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context("http://k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js", loginReferrer, null,
                        "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context("not-a-url", loginReferrer, null,
                        "script", "cross-site", null, "*/*")));

        // Only plausible KPSDK path/kind pairs qualify.
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context("https://k.twitchcdn.net/other.js", loginReferrer, null,
                        "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context("https://k.twitchcdn.net/p.js", "https://m.twitch.tv/", null,
                        "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, loginReferrer, null, "empty", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, loginReferrer, null, "iframe", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(mfc, loginReferrer, null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(mfc, loginReferrer, null, "iframe", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(fp, loginReferrer, null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(fp, loginReferrer, null, "empty", "cross-site", null, "*/*")));

        // Wrong, foreign or missing Twitch auth context.
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://m.twitch.tv/?sid=abc", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://m.twitch.tv/wv/auth/other", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://m.twitch.tv/other", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://www.twitch.tv/", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://www.twitch.tv/wv/auth/login", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://evil.example/", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://evil.example/wv/auth/login", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://m.twitch.tv.evil.example/wv/auth/login", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://evil.example@m.twitch.tv/wv/auth/login", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "http://m.twitch.tv/wv/auth/login", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, null, null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, null, null, "script", "cross-site", "https://m.twitch.tv", "*/*")));

        // Origin must be absent or consistent with the validated Referer host.
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, loginReferrer, null, "script", "cross-site", "https://evil.example", "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, loginReferrer, null, "script", "cross-site", "https://passport.twitch.tv", "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, "https://m.twitch.tv/", null, "script", "cross-site", "https://passport.twitch.tv", "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, loginReferrer, null, "script", "cross-site", "https://m.twitch.tv/other", "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(
                context(pjs, loginReferrer, null, "script", "cross-site", "https://m.twitch.tv/?x=1", "*/*")));
        assertFalse(HttpsShieldSupport.isTwitchAuthKpsdkRequest(null));
    }

    @Test
    public void allowsFirstPartyAssetScriptsForGitHubPages() {
        String asset = "https://github.githubassets.com/assets/foo.js";

        // Real browser request from github.com with full referrer and Origin.
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "https://github.com/owner/repo", null,
                        "script", "cross-site", "https://github.com", "*/*")));
        // Chromium's default cross-origin referrer is origin-only; Origin alone also suffices.
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "https://github.com/", null,
                        "script", "cross-site", null, "*/*")));
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, null, null,
                        "script", "cross-site", "https://github.com", "*/*")));
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "https://github.com/", null,
                        "script", "cross-site", "https://github.com", "*/*")));
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "https://github.com/search?q=js", null,
                        "script", "cross-site", null, "*/*")));
        // Subdomains of the allowed page domain are accepted.
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "https://gist.github.com/user/1", null,
                        "script", "cross-site", "https://gist.github.com", "*/*")));
        // Script classification can also come from the .js fallback without Sec-Fetch-Dest.
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "https://github.com/", null,
                        null, "cross-site", "https://github.com", "*/*")));
        // Case and explicit default HTTPS port are normalized like the Twitch exception.
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context("https://GITHUB.GITHUBASSETS.COM/assets/foo.js",
                        "HTTPS://GIST.GITHUB.COM/user/1", null,
                        "script", "cross-site", "https://github.com:443", "*/*")));
    }

    @Test
    public void firstPartyAssetScriptRequestRejectsWrongHostKindAndContext() {
        String asset = "https://github.githubassets.com/assets/foo.js";
        String githubReferrer = "https://github.com/";
        String githubOrigin = "https://github.com";

        // Only script requests qualify.
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, githubReferrer, null, "empty", "cross-site", githubOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, githubReferrer, null, "iframe", "cross-site", githubOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, githubReferrer, null, "document", "cross-site", githubOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context("https://github.githubassets.com/assets/data", githubReferrer, null,
                        null, "cross-site", githubOrigin, "application/json")));

        // Target host must be exactly github.githubassets.com over HTTPS.
        for (String target : new String[]{
                "https://github.githubassets.com.evil.example/assets/foo.js",
                "https://evil-githubassets.com/assets/foo.js",
                "https://evilgithubassets.com/assets/foo.js",
                "https://sub.github.githubassets.com/assets/foo.js",
                "https://githubassets.com/assets/foo.js",
                "https://github.githubassets.com:8443/assets/foo.js",
                "https://github.githubassets.com@evil.example/assets/foo.js",
                "https://evil.example@github.githubassets.com/assets/foo.js",
                "http://github.githubassets.com/assets/foo.js",
                "https://github.githubassets.com./assets/foo.js",
                "not-a-url"}) {
            assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                    context(target, githubReferrer, null, "script", "cross-site", githubOrigin, "*/*")),
                    "should reject target " + target);
        }

        // Missing or malformed context fails closed.
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(null));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, null, null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "null", null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, null, null, "script", "cross-site", "null", "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "null", null, "script", "cross-site", "null", "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "not-a-url", null, "script", "cross-site", githubOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, githubReferrer, null, "script", "cross-site", "not-a-url", "*/*")));

        // Foreign or spoofed source contexts must match github.com or a subdomain, over HTTPS.
        for (String source : new String[]{
                "https://evil.example/",
                "https://github.com.evil.example/",
                "https://evilgithub.com/",
                "https://notgithub.com/",
                "https://github.com@evil.example/",
                "https://evil.example@github.com/",
                "https://github.com:8443/",
                "http://github.com/",
                "https://github.com/?x=1#fragment"}) {
            assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                    context(asset, source, null, "script", "cross-site", null, "*/*")),
                    "should reject referrer " + source);
            assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                    context(asset, null, null, "script", "cross-site", source, "*/*")),
                    "should reject origin " + source);
        }

        // Origin must be a bare HTTPS origin, no path/query/fragment.
        for (String origin : new String[]{
                "https://github.com/other",
                "https://github.com/?x=1",
                "https://github.com/#fragment",
                "https://github.com.evil.example",
                "https://evil.example"}) {
            assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                    context(asset, githubReferrer, null, "script", "cross-site", origin, "*/*")),
                    "should reject origin " + origin);
        }

        // If both headers are present, both must match the allowed page domain.
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, githubReferrer, null, "script", "cross-site", "https://evil.example", "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "https://evil.example/", null, "script", "cross-site", githubOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "https://github.com.evil.example/", null, "script", "cross-site", githubOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, githubReferrer, null, "script", "cross-site", "https://evilgithub.com", "*/*")));
    }

    @Test
    public void allowsDynamicGitHubAssetChunkImports() {
        String asset = "https://github.githubassets.com/assets/chunk-123.js";
        String assetReferrer = "https://github.githubassets.com/assets/index-abc.js";

        // Dynamic import() chunks report the asset host itself as initiator.
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, assetReferrer, null,
                        "script", "cross-site", "https://github.githubassets.com", "*/*")));
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, assetReferrer, null,
                        "script", "cross-site", null, "*/*")));
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, null, null,
                        "script", "cross-site", "https://github.githubassets.com", "*/*")));
        assertTrue(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "HTTPS://GITHUB.GITHUBASSETS.COM/assets/index.js", null,
                        "script", "cross-site", "https://GITHUB.GITHUBASSETS.COM:443", "*/*")));
    }

    @Test
    public void dynamicGitHubAssetChunkImportRejectsUnsafeContext() {
        String asset = "https://github.githubassets.com/assets/chunk-123.js";
        String assetReferrer = "https://github.githubassets.com/assets/index-abc.js";
        String assetOrigin = "https://github.githubassets.com";

        // Foreign, mixed, spoofed, plain HTTP, malformed or null initiators fail closed.
        for (String bad : new String[]{
                "https://evil.example/",
                "https://sub.github.githubassets.com/",
                "https://github.githubassets.com.evil.example/",
                "https://evilgithubassets.com/",
                "https://github.githubassets.com@evil.example/",
                "https://evil.example@github.githubassets.com/",
                "https://github.githubassets.com:8443/",
                "http://github.githubassets.com/",
                "null",
                "not-a-url",
                "https://github.githubassets.com/?x=1#fragment"}) {
            assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                    context(asset, bad, null, "script", "cross-site", null, "*/*")),
                    "should reject referrer " + bad);
            assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                    context(asset, null, null, "script", "cross-site", bad, "*/*")),
                    "should reject origin " + bad);
        }
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, assetReferrer, null, "script", "cross-site", "https://evil.example", "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, "https://evil.example/", null, "script", "cross-site", assetOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, assetReferrer, null, "script", "cross-site", "https://github.githubassets.com/assets/x", "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, null, null, "script", "cross-site", null, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, assetReferrer, null, "empty", "cross-site", assetOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context(asset, assetReferrer, null, "document", "cross-site", assetOrigin, "*/*")));

        // The asset-host initiator must not widen the accepted target host.
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context("https://sub.github.githubassets.com/assets/chunk.js",
                        assetReferrer, null, "script", "cross-site", assetOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context("https://github.githubassets.com.evil.example/assets/chunk.js",
                        assetReferrer, null, "script", "cross-site", assetOrigin, "*/*")));
        assertFalse(HttpsShieldSupport.isFirstPartyAssetScriptRequest(
                context("http://github.githubassets.com/assets/chunk.js",
                        assetReferrer, null, "script", "cross-site", assetOrigin, "*/*")));
    }

    @Test
    public void recognizesFingerprintHeadersCaseInsensitively() {
        assertTrue(HttpsShieldSupport.isFingerprintHeader("Sec-CH-UA"));
        assertTrue(HttpsShieldSupport.isFingerprintHeader("sec-ch-ua-mobile"));
        assertTrue(HttpsShieldSupport.isFingerprintHeader("SEC-CH-UA-Platform"));
        assertTrue(HttpsShieldSupport.isFingerprintHeader("Device-Memory"));
        assertTrue(HttpsShieldSupport.isFingerprintHeader("downlink"));
        assertTrue(HttpsShieldSupport.isFingerprintHeader("ECT"));
        assertTrue(HttpsShieldSupport.isFingerprintHeader("Rtt"));
        assertTrue(HttpsShieldSupport.isFingerprintHeader("Save-Data"));
        assertTrue(HttpsShieldSupport.isFingerprintHeader("Viewport-Width"));
        assertTrue(HttpsShieldSupport.isFingerprintHeader("Width"));
        assertFalse(HttpsShieldSupport.isFingerprintHeader("Sec-CH-U"));
        assertFalse(HttpsShieldSupport.isFingerprintHeader("X-Device-Memory"));
        assertFalse(HttpsShieldSupport.isFingerprintHeader("Cookie"));
    }

    @Test
    public void removesMatchingHeadersCaseInsensitivelyAndKeepsOthers() {
        HttpHeaders headers = new DefaultHttpHeaders();
        headers.add("Sec-CH-UA", "v1");
        headers.add("sec-ch-ua-mobile", "?1");
        headers.add("DEVICE-MEMORY", "8");
        headers.add("X-Keep", "yes");

        assertTrue(HttpsShieldSupport.removeHeaders(headers, HttpsShieldSupport::isFingerprintHeader));
        assertFalse(headers.contains("Sec-CH-UA"));
        assertFalse(headers.contains("sec-ch-ua-mobile"));
        assertFalse(headers.contains("Device-Memory"));
        assertEquals("yes", headers.get("X-Keep"));
        assertFalse(HttpsShieldSupport.removeHeaders(headers, HttpsShieldSupport::isFingerprintHeader));
        assertEquals("yes", headers.get("X-Keep"));
    }

    private ImmutableTransactionContext context(String url, String referrer, String referrerHostname,
                                                 String dest, String secFetchSite, String origin, String accept) {
        return new ImmutableTransactionContext(null, url, referrer, null, referrerHostname, accept,
                Decision.NO_DECISION, null, false, dest, secFetchSite, null, origin, "GET", null);
    }
}
