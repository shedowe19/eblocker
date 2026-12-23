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
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.WhiteListConfig;
import org.eblocker.server.common.data.HttpsShieldMode;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.icap.transaction.AbstractTransaction;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HttpsShieldRequestProcessorTest {

    private FeatureServiceSubscriber featureService;
    private BaseURLs baseURLs;
    private HttpsShieldRequestProcessor processor;

    @BeforeEach
    public void setUp() {
        featureService = mock(FeatureServiceSubscriber.class);
        baseURLs = mock(BaseURLs.class);
        when(baseURLs.matchesAny(anyString())).thenReturn(false);
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.OFF);
        processor = new HttpsShieldRequestProcessor(featureService, baseURLs);
    }

    @Test
    public void offModeDoesNothing() {
        FullHttpRequest request = request("https://tracker.net/lib.js");
        request.headers().set("Sec-CH-UA", "v1");
        request.headers().set("Cookie", "session=1");
        Transaction tx = transaction(request, "https://tracker.net/lib.js", "script", "cross-site", null, null, null, null);

        assertTrue(processor.process(tx));

        verify(tx, never()).block();
        verify(tx, never()).setHeadersChanged(anyBoolean());
        assertEqualsValue("v1", request.headers().get("Sec-CH-UA"));
        assertEqualsValue("session=1", request.headers().get("Cookie"));
    }

    @Test
    public void standardBlocksThirdPartyScriptWithoutHtmlBlockPageApi() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);
        FullHttpRequest request = request("https://tracker.net/lib.js");
        Transaction tx = transaction(request, "https://tracker.net/lib.js", "script", "cross-site", null, null, null, null);

        assertFalse(processor.process(tx));

        verify(tx).block();
        verify(tx, never()).noContent();
        verify(tx, never()).redirect(anyString());
        verify(tx, never()).setComplete(true);
    }

    @Test
    public void standardAllowsFirstPartyAndSameSiteScripts() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);
        FullHttpRequest request = request("https://cdn.example.com/lib.js");
        Transaction firstParty = transaction(request, "https://cdn.example.com/lib.js", "script", null,
                "https://www.example.com/", null, null, null);
        assertTrue(processor.process(firstParty));
        verify(firstParty, never()).block();

        FullHttpRequest request2 = request("https://cdn.news.co.uk/lib.js");
        Transaction sameSite = transaction(request2, "https://cdn.news.co.uk/lib.js", "script", null,
                "https://www.news.co.uk/", null, null, null);
        assertTrue(processor.process(sameSite));
        verify(sameSite, never()).block();
    }

    @Test
    public void standardBlocksCrossSiteCoUkScript() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);
        FullHttpRequest request = request("https://cdn.other.co.uk/lib.js");
        Transaction tx = transaction(request, "https://cdn.other.co.uk/lib.js", "script", null,
                "https://www.news.co.uk/", null, null, null);

        assertFalse(processor.process(tx));
        verify(tx).block();
    }

    @Test
    public void standardDoesNotBlockThirdPartyFramesOrXhr() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);

        Transaction frame = transaction(request("https://tracker.net/frame.html"), "https://tracker.net/frame.html",
                "iframe", "cross-site", null, null, null, null);
        assertTrue(processor.process(frame));
        verify(frame, never()).block();

        Transaction xhr = transaction(request("https://tracker.net/api"), "https://tracker.net/api",
                "empty", "cross-site", null, null, null, null);
        assertTrue(processor.process(xhr));
        verify(xhr, never()).block();
    }

    @Test
    public void strictBlocksThirdPartyScriptsFramesAndXhrFetch() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);

        for (String dest : new String[]{ "script", "iframe", "frame", "fencedframe", "empty" }) {
            Transaction tx = transaction(request("https://tracker.net/resource"), "https://tracker.net/resource",
                    dest, "cross-site", null, null, null, null);
            assertFalse(processor.process(tx), "should block dest " + dest);
            verify(tx).block();
        }

        Transaction xhr = transaction(request("https://tracker.net/api"), "https://tracker.net/api",
                null, "cross-site", null, null, null, "XMLHttpRequest");
        assertFalse(processor.process(xhr));
        verify(xhr).block();
    }

    @Test
    public void strictAllowsFirstPartyFramesAndXhr() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);

        Transaction frame = transaction(request("https://app.example.com/frame"), "https://app.example.com/frame",
                "iframe", null, "https://www.example.com/", null, null, null);
        assertTrue(processor.process(frame));
        verify(frame, never()).block();

        Transaction xhr = transaction(request("https://api.example.com/data"), "https://api.example.com/data",
                "empty", null, "https://www.example.com/", null, null, null);
        assertTrue(processor.process(xhr));
        verify(xhr, never()).block();
    }

    @Test
    public void neverBlocksMainDocumentNavigation() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);

        Transaction doc = transaction(request("https://tracker.net/landing"), "https://tracker.net/landing",
                "document", "cross-site", null, null, null, null);
        assertTrue(processor.process(doc));
        verify(doc, never()).block();

        Transaction legacyDoc = transaction(request("https://tracker.net/landing"), "https://tracker.net/landing",
                null, null, "https://news.example.com/", null, "text/html,application/xhtml+xml", null);
        assertTrue(processor.process(legacyDoc));
        verify(legacyDoc, never()).block();
    }

    @Test
    public void standardFallbackScriptDetection() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);

        Transaction jsExtension = transaction(request("https://tracker.net/static/app.js?v=2"), "https://tracker.net/static/app.js?v=2",
                null, null, "https://news.example.com/", null, "*/*", null);
        assertFalse(processor.process(jsExtension));
        verify(jsExtension).block();

        Transaction jsAccept = transaction(request("https://tracker.net/loader"), "https://tracker.net/loader",
                null, null, "https://news.example.com/", null, "application/javascript", null);
        assertFalse(processor.process(jsAccept));
        verify(jsAccept).block();

        Transaction htmlNavigationToJs = transaction(request("https://tracker.net/app.js"), "https://tracker.net/app.js",
                null, null, "https://news.example.com/", null, "text/html", null);
        assertTrue(processor.process(htmlNavigationToJs));
        verify(htmlNavigationToJs, never()).block();
    }

    @Test
    public void strictFallbackXhrFetchDetection() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);

        Transaction xrw = transaction(request("https://tracker.net/api"), "https://tracker.net/api",
                null, null, "https://news.example.com/", null, null, "XMLHttpRequest");
        assertFalse(processor.process(xrw));
        verify(xrw).block();

        Transaction json = transaction(request("https://tracker.net/api"), "https://tracker.net/api",
                null, null, "https://news.example.com/", null, "application/json", null);
        assertFalse(processor.process(json));
        verify(json).block();
    }

    @Test
    public void missingContextFailsOpenAndDoesNotTouchCookie() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        FullHttpRequest request = request("https://tracker.net/lib.js");
        request.headers().set("Cookie", "session=1");
        Transaction tx = transaction(request, "https://tracker.net/lib.js", "script", null, null, null, null, null);

        assertTrue(processor.process(tx));
        verify(tx, never()).block();
        assertEqualsValue("session=1", request.headers().get("Cookie"));
    }

    @Test
    public void malformedUrlFailsOpen() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        FullHttpRequest request = request("http:///lib.js");
        Transaction tx = transaction(request, "http:///lib.js", "script", "cross-site", null, null, null, null);

        assertTrue(processor.process(tx));
        verify(tx, never()).block();
    }

    @Test
    public void originIsUsedAsThirdPartyFallback() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        FullHttpRequest request = request("https://tracker.net/lib.js");
        Transaction tx = transaction(request, "https://tracker.net/lib.js", "script", null, null,
                "https://news.example.com", null, null);

        assertFalse(processor.process(tx));
        verify(tx).block();
    }

    @Test
    public void sameSiteAndNoneSecFetchSiteAreNotThirdParty() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        for (String site : new String[]{ "same-site", "same-origin", "none" }) {
            Transaction tx = transaction(request("https://tracker.net/lib.js"), "https://tracker.net/lib.js",
                    "script", site, null, null, null, null);
            assertTrue(processor.process(tx), "should allow " + site);
            verify(tx, never()).block();
        }
    }

    @Test
    public void removesFingerprintHeadersCaseInsensitivelyInStandardAndStrict() {
        for (HttpsShieldMode mode : new HttpsShieldMode[]{ HttpsShieldMode.STANDARD, HttpsShieldMode.STRICT }) {
            when(featureService.getHttpsShieldMode()).thenReturn(mode);
            FullHttpRequest request = request("https://cdn.example.com/app.js");
            request.headers().set("Sec-CH-UA", "v1");
            request.headers().set("sec-ch-ua-mobile", "?1");
            request.headers().set("SEC-CH-UA-Platform", "\"Linux\"");
            request.headers().set("Device-Memory", "8");
            request.headers().set("Downlink", "10");
            request.headers().set("ECT", "4g");
            request.headers().set("Rtt", "50");
            request.headers().set("Save-Data", "on");
            request.headers().set("Viewport-Width", "1920");
            request.headers().set("Width", "1200");
            request.headers().set("X-Keep", "yes");
            Transaction tx = transaction(request, "https://cdn.example.com/app.js", "script", null,
                    "https://www.example.com/", null, null, null);

            assertTrue(processor.process(tx));

            for (String header : new String[]{ "Sec-CH-UA", "sec-ch-ua-mobile", "SEC-CH-UA-Platform", "Device-Memory",
                    "Downlink", "ECT", "Rtt", "Save-Data", "Viewport-Width", "Width" }) {
                assertNull(request.headers().get(header), "header should be removed: " + header);
            }
            assertEqualsValue("yes", request.headers().get("X-Keep"));
            verify(tx).setHeadersChanged(true);
        }
    }

    @Test
    public void noFingerprintHeadersDoesNotMarkHeadersChanged() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);
        FullHttpRequest request = request("https://cdn.example.com/app.js");
        request.headers().set("X-Keep", "yes");
        Transaction tx = transaction(request, "https://cdn.example.com/app.js", "script", null,
                "https://www.example.com/", null, null, null);

        assertTrue(processor.process(tx));
        verify(tx, never()).setHeadersChanged(anyBoolean());
        assertEqualsValue("yes", request.headers().get("X-Keep"));
    }

    @Test
    public void strictRemovesCookieHeaderOnlyForThirdPartySubresources() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);

        FullHttpRequest thirdPartyRequest = request("https://tracker.net/pixel.png");
        thirdPartyRequest.headers().set("CoOkIe", "id=abc");
        Transaction thirdParty = transaction(thirdPartyRequest, "https://tracker.net/pixel.png",
                "image", "cross-site", null, null, null, null);
        assertTrue(processor.process(thirdParty));
        assertNull(thirdPartyRequest.headers().get("Cookie"));
        verify(thirdParty).setHeadersChanged(true);

        FullHttpRequest firstPartyRequest = request("https://cdn.example.com/pixel.png");
        firstPartyRequest.headers().set("Cookie", "id=abc");
        Transaction firstParty = transaction(firstPartyRequest, "https://cdn.example.com/pixel.png",
                "image", null, "https://www.example.com/", null, null, null);
        assertTrue(processor.process(firstParty));
        assertEqualsValue("id=abc", firstPartyRequest.headers().get("Cookie"));

        FullHttpRequest documentRequest = request("https://tracker.net/landing");
        documentRequest.headers().set("Cookie", "id=abc");
        Transaction document = transaction(documentRequest, "https://tracker.net/landing",
                "document", "cross-site", null, null, null, null);
        assertTrue(processor.process(document));
        assertEqualsValue("id=abc", documentRequest.headers().get("Cookie"));
    }

    @Test
    public void standardDoesNotRemoveCookieHeader() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);
        FullHttpRequest request = request("https://tracker.net/pixel.png");
        request.headers().set("Cookie", "id=abc");
        Transaction tx = transaction(request, "https://tracker.net/pixel.png", "image", "cross-site", null, null, null, null);

        assertTrue(processor.process(tx));
        assertEqualsValue("id=abc", request.headers().get("Cookie"));
    }

    @Test
    public void excludedTransactionsAreLeftUntouched() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);

        // Preview
        FullHttpRequest previewRequest = request("https://tracker.net/lib.js");
        previewRequest.headers().set("Sec-CH-UA", "v1");
        Transaction preview = transaction(previewRequest, "https://tracker.net/lib.js", "script", "cross-site", null, null, null, null);
        when(preview.isPreview()).thenReturn(true);
        assertTrue(processor.process(preview));
        verify(preview, never()).block();
        assertEqualsValue("v1", previewRequest.headers().get("Sec-CH-UA"));

        // Explicitly passed/whitelisted transaction
        Transaction pass = transaction(request("https://tracker.net/lib.js"), "https://tracker.net/lib.js", "script", "cross-site", null, null, null, null);
        when(pass.getDecision()).thenReturn(Decision.PASS);
        assertTrue(processor.process(pass));
        verify(pass, never()).block();

        // Page whitelist for ads or trackers
        for (WhiteListConfig whitelist : new WhiteListConfig[]{ new WhiteListConfig(true, false), new WhiteListConfig(false, true) }) {
            PageContext pageContext = mock(PageContext.class);
            when(pageContext.getWhiteListConfig()).thenReturn(whitelist);
            Transaction whitelisted = transaction(request("https://tracker.net/lib.js"), "https://tracker.net/lib.js", "script", "cross-site", null, null, null, null);
            when(whitelisted.getPageContext()).thenReturn(pageContext);
            assertTrue(processor.process(whitelisted));
            verify(whitelisted, never()).block();
        }

        // eBlocker internal URL
        FullHttpRequest internalRequest = request("http://192.168.3.10:3443/lib.js");
        when(baseURLs.matchesAny("http://192.168.3.10:3443/lib.js")).thenReturn(true);
        Transaction internal = transaction(internalRequest, "http://192.168.3.10:3443/lib.js", "script", "cross-site", null, null, null, null);
        assertTrue(processor.process(internal));
        verify(internal, never()).block();

        // Local host and private IP
        Transaction local = transaction(request("http://localhost/lib.js"), "http://localhost/lib.js", "script", "cross-site", null, null, null, null);
        assertTrue(processor.process(local));
        verify(local, never()).block();
        Transaction privateIp = transaction(request("http://192.168.1.5/lib.js"), "http://192.168.1.5/lib.js", "script", "cross-site", null, null, null, null);
        assertTrue(processor.process(privateIp));
        verify(privateIp, never()).block();
    }

    @Test
    public void standardAndStrictAllowTwitchAuthKpsdkScriptForLoginAndSignup() {
        for (HttpsShieldMode mode : new HttpsShieldMode[]{ HttpsShieldMode.STANDARD, HttpsShieldMode.STRICT }) {
            when(featureService.getHttpsShieldMode()).thenReturn(mode);
            for (String referrer : new String[]{
                    "https://m.twitch.tv/wv/auth/login?sid=110852f4-06e9-4777-aec7-2d3939564b8f",
                    "https://m.twitch.tv/wv/auth/signup?sid=110852f4-06e9-4777-aec7-2d3939564b8f"}) {
                FullHttpRequest request = request("https://k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js");
                Transaction tx = transaction(request, "https://k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js",
                        "script", "cross-site", referrer, null, "*/*", null);

                assertTrue(processor.process(tx), "should allow KPSDK script in " + mode + " for " + referrer);
                verify(tx, never()).block();
            }
        }
    }

    @Test
    public void strictAllowsTwitchAuthKpsdkScriptButStillRemovesCookiesAndFingerprintHeaders() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        String url = "https://k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js";
        FullHttpRequest request = request(url);
        request.headers().set("Cookie", "session=1");
        request.headers().set("Sec-CH-UA", "v1");
        Transaction tx = transaction(request, url, "script", "cross-site",
                "https://m.twitch.tv/", null, "*/*", null);

        assertTrue(processor.process(tx));

        verify(tx, never()).block();
        assertNull(request.headers().get("Cookie"));
        assertNull(request.headers().get("Sec-CH-UA"));
        verify(tx).setHeadersChanged(true);
    }

    @Test
    public void standardAndStrictAllowRealOriginOnlyTwitchAuthKpsdkRequests() {
        String base = "https://k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/";
        for (HttpsShieldMode mode : new HttpsShieldMode[]{ HttpsShieldMode.STANDARD, HttpsShieldMode.STRICT }) {
            // Chromium's default cross-origin referrer is only https://m.twitch.tv/.
            assertAllowedTwitchKpsdkRequest(mode, base + "p.js", "script", "https://m.twitch.tv/", null);
            assertAllowedTwitchKpsdkRequest(mode, base + "mfc", "empty", "https://m.twitch.tv/", "https://m.twitch.tv");
            assertAllowedTwitchKpsdkRequest(mode, base + "fp?x-kpsdk-v=j-1.2.1124", "iframe", "https://m.twitch.tv/", null);
        }
    }

    @Test
    public void twitchAuthKpsdkRequestExceptionIsNarrow() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        String base = "https://k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/";
        String url = base + "p.js";
        String loginReferrer = "https://m.twitch.tv/wv/auth/login?sid=abc";

        // Foreign or unsuitable referrer, including other m.twitch.tv paths and www.twitch.tv.
        for (String referrer : new String[]{
                "https://www.twitch.tv/",
                "https://www.twitch.tv/wv/auth/login",
                "https://m.twitch.tv/?sid=abc",
                "https://m.twitch.tv/wv/auth/other",
                "https://m.twitch.tv/other",
                "https://evil.example/",
                "https://evil.example/wv/auth/login",
                "https://m.twitch.tv.evil.example/wv/auth/login"}) {
            Transaction tx = transaction(request(url), url, "script", "cross-site", referrer, null, "*/*", null);
            assertFalse(processor.process(tx), "should block referrer " + referrer);
            verify(tx).block();
        }

        // Missing context must not unlock the exception.
        Transaction missingContext = transaction(request(url), url, "script", "cross-site", null, null, "*/*", null);
        assertFalse(processor.process(missingContext));
        verify(missingContext).block();

        // Origin alone cannot prove the Twitch auth context.
        Transaction originOnly = transaction(request(url), url, "script", "cross-site", null, "https://m.twitch.tv", "*/*", null);
        assertFalse(processor.process(originOnly));
        verify(originOnly).block();

        // Conflicting Origin must not be accepted.
        Transaction conflictingOrigin = transaction(request(url), url, "script", "cross-site", loginReferrer, "https://evil.example", "*/*", null);
        assertFalse(processor.process(conflictingOrigin));
        verify(conflictingOrigin).block();
        Transaction mismatchedOrigin = transaction(request(url), url, "script", "cross-site", "https://m.twitch.tv/", "https://passport.twitch.tv", "*/*", null);
        assertFalse(processor.process(mismatchedOrigin));
        verify(mismatchedOrigin).block();

        // Only the exact k.twitchcdn.net host is exempt, without subdomains, suffixes or userinfo.
        for (String otherHostUrl : new String[]{
                "https://sub.k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js",
                "https://k.twitchcdn.net.evil.example/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js",
                "https://k.twitchcdn.net@evil.example/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js",
                "https://evil.example@k.twitchcdn.net/149e9513-01fa-4fb0-aad4-566afd725d1b/2d206a39-8ed7-437e-a3be-862e0f06eea3/p.js"}) {
            Transaction tx = transaction(request(otherHostUrl), otherHostUrl, "script", "cross-site", loginReferrer, null, "*/*", null);
            assertFalse(processor.process(tx), "should block target " + otherHostUrl);
            verify(tx).block();
        }

        // Only plausible KPSDK paths and matching request kinds are exempt.
        String otherKpsdkPath = "https://k.twitchcdn.net/other.js";
        Transaction otherPath = transaction(request(otherKpsdkPath), otherKpsdkPath, "script", "cross-site", loginReferrer, null, "*/*", null);
        assertFalse(processor.process(otherPath));
        verify(otherPath).block();
        Transaction originOnlyOtherPath = transaction(request(otherKpsdkPath), otherKpsdkPath, "script", "cross-site", "https://m.twitch.tv/", null, "*/*", null);
        assertFalse(processor.process(originOnlyOtherPath));
        verify(originOnlyOtherPath).block();

        Transaction pjsAsFrame = transaction(request(url), url, "iframe", "cross-site", "https://m.twitch.tv/", null, "*/*", null);
        assertFalse(processor.process(pjsAsFrame));
        verify(pjsAsFrame).block();
        String mfcUrl = base + "mfc";
        Transaction mfcAsScript = transaction(request(mfcUrl), mfcUrl, "script", "cross-site", "https://m.twitch.tv/", null, "*/*", null);
        assertFalse(processor.process(mfcAsScript));
        verify(mfcAsScript).block();
        String fpUrl = base + "fp?x-kpsdk-v=j-1.2.1124";
        Transaction fpAsXhr = transaction(request(fpUrl), fpUrl, "empty", "cross-site", "https://m.twitch.tv/", null, "*/*", null);
        assertFalse(processor.process(fpAsXhr));
        verify(fpAsXhr).block();

        // Other third-party scripts, frames and XHR/fetch remain blocked even inside the auth portal.
        String trackerUrl = "https://tracker.net/lib.js";
        Transaction otherScript = transaction(request(trackerUrl), trackerUrl, "script", "cross-site", loginReferrer, null, "*/*", null);
        assertFalse(processor.process(otherScript));
        verify(otherScript).block();
        String trackerFrameUrl = "https://tracker.net/frame.html";
        Transaction otherFrame = transaction(request(trackerFrameUrl), trackerFrameUrl, "iframe", "cross-site", "https://m.twitch.tv/", null, "*/*", null);
        assertFalse(processor.process(otherFrame));
        verify(otherFrame).block();
        String trackerApiUrl = "https://tracker.net/api";
        Transaction otherXhr = transaction(request(trackerApiUrl), trackerApiUrl, "empty", "cross-site", "https://m.twitch.tv/", null, "*/*", null);
        assertFalse(processor.process(otherXhr));
        verify(otherXhr).block();
    }

    @Test
    public void standardAndStrictAllowGitHubFirstPartyAssetScripts() {
        String url = "https://github.githubassets.com/assets/foo.js";
        for (HttpsShieldMode mode : new HttpsShieldMode[]{ HttpsShieldMode.STANDARD, HttpsShieldMode.STRICT }) {
            when(featureService.getHttpsShieldMode()).thenReturn(mode);

            // Real browser request: cross-site module script with Referer and Origin.
            Transaction fullContext = transaction(request(url), url, "script", "cross-site",
                    "https://github.com/owner/repo", "https://github.com", "*/*", null);
            assertTrue(processor.process(fullContext), "should allow GitHub asset in " + mode);
            verify(fullContext, never()).block();

            // Origin-only referrer (Chromium default for cross-origin requests).
            Transaction originOnlyReferrer = transaction(request(url), url, "script", "cross-site",
                    "https://github.com/", null, "*/*", null);
            assertTrue(processor.process(originOnlyReferrer), "should allow origin-only referrer in " + mode);
            verify(originOnlyReferrer, never()).block();

            // Origin header without Referer.
            Transaction originOnly = transaction(request(url), url, "script", "cross-site",
                    null, "https://github.com", "*/*", null);
            assertTrue(processor.process(originOnly), "should allow Origin-only context in " + mode);
            verify(originOnly, never()).block();

            // GitHub subdomains such as gist.github.com are allowed page domains.
            Transaction subdomain = transaction(request(url), url, "script", "cross-site",
                    "https://gist.github.com/user/repo", "https://gist.github.com", "*/*", null);
            assertTrue(processor.process(subdomain), "should allow gist.github.com in " + mode);
            verify(subdomain, never()).block();
        }
    }

    @Test
    public void standardAndStrictAllowDynamicGitHubAssetChunkImports() {
        String url = "https://github.githubassets.com/assets/chunk-123.js";
        String referrer = "https://github.githubassets.com/assets/index-abc.js";
        String origin = "https://github.githubassets.com";
        for (HttpsShieldMode mode : new HttpsShieldMode[]{ HttpsShieldMode.STANDARD, HttpsShieldMode.STRICT }) {
            when(featureService.getHttpsShieldMode()).thenReturn(mode);

            Transaction withOrigin = transaction(request(url), url, "script", "cross-site",
                    referrer, origin, "*/*", null);
            assertTrue(processor.process(withOrigin), "should allow dynamic chunk in " + mode);
            verify(withOrigin, never()).block();

            Transaction withoutOrigin = transaction(request(url), url, "script", "cross-site",
                    referrer, null, "*/*", null);
            assertTrue(processor.process(withoutOrigin), "should allow dynamic chunk without Origin in " + mode);
            verify(withoutOrigin, never()).block();

            Transaction originOnly = transaction(request(url), url, "script", "cross-site",
                    null, origin, "*/*", null);
            assertTrue(processor.process(originOnly), "should allow dynamic chunk with Origin only in " + mode);
            verify(originOnly, never()).block();
        }
    }

    @Test
    public void strictDynamicGitHubAssetChunkImportStillRemovesCookiesAndFingerprintHeaders() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        String url = "https://github.githubassets.com/assets/chunk-123.js";
        FullHttpRequest request = request(url);
        request.headers().set("Cookie", "session=1");
        request.headers().set("Sec-CH-UA", "v1");
        Transaction tx = transaction(request, url, "script", "cross-site",
                "https://github.githubassets.com/assets/index-abc.js",
                "https://github.githubassets.com", "*/*", null);

        assertTrue(processor.process(tx));
        verify(tx, never()).block();
        assertNull(request.headers().get("Cookie"));
        assertNull(request.headers().get("Sec-CH-UA"));
        verify(tx).setHeadersChanged(true);
    }

    @Test
    public void dynamicGitHubAssetChunkImportExceptionIsNarrow() {
        String url = "https://github.githubassets.com/assets/chunk-123.js";
        String referrer = "https://github.githubassets.com/assets/index-abc.js";
        String origin = "https://github.githubassets.com";
        for (HttpsShieldMode mode : new HttpsShieldMode[]{ HttpsShieldMode.STANDARD, HttpsShieldMode.STRICT }) {
            when(featureService.getHttpsShieldMode()).thenReturn(mode);

            // Foreign and mixed initiators stay blocked.
            for (String bad : new String[]{
                    "https://evil.example/",
                    "https://sub.github.githubassets.com/",
                    "https://github.githubassets.com.evil.example/",
                    "https://github.githubassets.com@evil.example/",
                    "https://evil.example@github.githubassets.com/",
                    "https://github.githubassets.com:8443/",
                    "http://github.githubassets.com/",
                    "null"}) {
                Transaction badReferrer = transaction(request(url), url, "script", "cross-site",
                        bad, origin, "*/*", null);
                assertFalse(processor.process(badReferrer), "should block referrer " + bad + " in " + mode);
                verify(badReferrer).block();

                Transaction badOrigin = transaction(request(url), url, "script", "cross-site",
                        referrer, bad, "*/*", null);
                assertFalse(processor.process(badOrigin), "should block origin " + bad + " in " + mode);
                verify(badOrigin).block();
            }
            Transaction mixed = transaction(request(url), url, "script", "cross-site",
                    referrer, "https://evil.example", "*/*", null);
            assertFalse(processor.process(mixed), "should block mixed context in " + mode);
            verify(mixed).block();

            // Spoofed target hosts and non-script requests stay blocked.
            for (String target : new String[]{
                    "https://github.githubassets.com.evil.example/assets/chunk.js",
                    "https://sub.github.githubassets.com/assets/chunk.js",
                    "https://github.githubassets.com:8443/assets/chunk.js",
                    "http://github.githubassets.com/assets/chunk.js"}) {
                Transaction tx = transaction(request(target), target, "script", "cross-site",
                        referrer, origin, "*/*", null);
                assertFalse(processor.process(tx), "should block target " + target + " in " + mode);
                verify(tx).block();
            }
            if (HttpsShieldMode.STRICT.equals(mode)) {
                for (String dest : new String[]{ "empty", "iframe", "frame" }) {
                    Transaction tx = transaction(request(url), url, dest, "cross-site",
                            referrer, origin, "*/*", null);
                    assertFalse(processor.process(tx), "should block dest " + dest + " in " + mode);
                    verify(tx).block();
                }
            }
        }
    }

    @Test
    public void allowedGitHubAssetScriptDoesNotProduceBlockResponse() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);
        String url = "https://github.githubassets.com/assets/foo.js";
        FullHttpRequest request = request(url);
        request.headers().set("Sec-Fetch-Dest", "script");
        request.headers().set("Sec-Fetch-Site", "cross-site");
        request.headers().set("Referer", "https://github.com/owner/repo");
        request.headers().set("Origin", "https://github.com");
        StubTransaction tx = new StubTransaction(request, null);

        assertTrue(processor.process(tx));
        assertFalse(tx.isResponse());
        assertNull(tx.getResponse());
    }

    @Test
    public void strictAllowsGitHubAssetScriptButStillRemovesCookiesAndFingerprintHeaders() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        String url = "https://github.githubassets.com/assets/foo.js";
        FullHttpRequest request = request(url);
        request.headers().set("Cookie", "session=1");
        request.headers().set("Sec-CH-UA", "v1");
        Transaction tx = transaction(request, url, "script", "cross-site",
                "https://github.com/owner/repo", "https://github.com", "*/*", null);

        assertTrue(processor.process(tx));

        verify(tx, never()).block();
        assertNull(request.headers().get("Cookie"));
        assertNull(request.headers().get("Sec-CH-UA"));
        verify(tx).setHeadersChanged(true);
    }

    @Test
    public void githubAssetScriptExceptionIsNarrow() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        String url = "https://github.githubassets.com/assets/foo.js";
        String githubReferrer = "https://github.com/owner/repo";
        String githubOrigin = "https://github.com";

        // Real third-party scripts remain blocked even inside the GitHub page context.
        String trackerUrl = "https://tracker.net/lib.js";
        Transaction otherScript = transaction(request(trackerUrl), trackerUrl, "script", "cross-site",
                githubReferrer, githubOrigin, "*/*", null);
        assertFalse(processor.process(otherScript));
        verify(otherScript).block();

        // Target host spoofing, suffix tricks, userinfo/ports and plain HTTP remain blocked.
        for (String target : new String[]{
                "https://github.githubassets.com.evil.example/assets/foo.js",
                "https://evil-githubassets.com/assets/foo.js",
                "https://sub.github.githubassets.com/assets/foo.js",
                "https://github.githubassets.com@evil.example/assets/foo.js",
                "https://evil.example@github.githubassets.com/assets/foo.js",
                "https://github.githubassets.com:8443/assets/foo.js",
                "http://github.githubassets.com/assets/foo.js"}) {
            Transaction tx = transaction(request(target), target, "script", "cross-site",
                    githubReferrer, githubOrigin, "*/*", null);
            assertFalse(processor.process(tx), "should block target " + target);
            verify(tx).block();
        }

        // Source spoofing and foreign/mismatched Referer/Origin remain blocked.
        for (String source : new String[]{
                "https://evil.example/",
                "https://github.com.evil.example/",
                "https://evilgithub.com/",
                "http://github.com/",
                "null"}) {
            Transaction badReferrer = transaction(request(url), url, "script", "cross-site",
                    source, githubOrigin, "*/*", null);
            assertFalse(processor.process(badReferrer), "should block referrer " + source);
            verify(badReferrer).block();

            Transaction badOrigin = transaction(request(url), url, "script", "cross-site",
                    githubReferrer, source, "*/*", null);
            assertFalse(processor.process(badOrigin), "should block origin " + source);
            verify(badOrigin).block();
        }

        // Missing or 'null' context cannot unlock the exception.
        Transaction missingContext = transaction(request(url), url, "script", "cross-site",
                null, null, "*/*", null);
        assertFalse(processor.process(missingContext));
        verify(missingContext).block();

        Transaction nullOrigin = transaction(request(url), url, "script", "cross-site",
                githubReferrer, "null", "*/*", null);
        assertFalse(processor.process(nullOrigin));
        verify(nullOrigin).block();

        Transaction mismatched = transaction(request(url), url, "script", "cross-site",
                githubReferrer, "https://evil.example", "*/*", null);
        assertFalse(processor.process(mismatched));
        verify(mismatched).block();

        // Non-script destinations on the GitHub asset host stay blocked in STRICT.
        for (String dest : new String[]{ "empty", "iframe", "frame" }) {
            Transaction tx = transaction(request(url), url, dest, "cross-site",
                    githubReferrer, githubOrigin, "*/*", null);
            assertFalse(processor.process(tx), "should block dest " + dest);
            verify(tx).block();
        }
    }

    @Test
    public void responseTransactionsAreIgnored() {
        FullHttpRequest request = request("https://tracker.net/lib.js");
        Transaction tx = transaction(request, "https://tracker.net/lib.js", "script", "cross-site", null, null, null, null);
        when(tx.isResponse()).thenReturn(true);

        assertTrue(processor.process(tx));
        verify(tx, never()).block();
    }

    @Test
    public void blockedScriptAndIframeUseSubresourceBlockResponsesWithoutHtmlBlockPage() {
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);
        FullHttpRequest script = request("https://tracker.net/lib.js");
        script.headers().set("Sec-Fetch-Dest", "script");
        StubTransaction scriptTx = new StubTransaction(script, "https://news.example.com/");

        assertFalse(processor.process(scriptTx));

        assertTrue(scriptTx.isResponse());
        assertEquals(HttpResponseStatus.TEMPORARY_REDIRECT, scriptTx.getResponse().status());
        assertEquals("about:blank", scriptTx.getResponse().headers().get("Location"));
        assertEquals(0, scriptTx.getResponse().content().readableBytes());

        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        FullHttpRequest iframe = request("https://tracker.net/frame.html");
        iframe.headers().set("Sec-Fetch-Dest", "iframe");
        StubTransaction iframeTx = new StubTransaction(iframe, "https://news.example.com/");

        assertFalse(processor.process(iframeTx));

        assertTrue(iframeTx.isResponse());
        assertEquals(HttpResponseStatus.OK, iframeTx.getResponse().status());
        assertTrue(iframeTx.getResponse().headers().get("Content-Type").startsWith("text/html"));
        assertEquals(0, iframeTx.getResponse().content().readableBytes());
    }

    private static final class StubTransaction extends AbstractTransaction {
        private FullHttpRequest request;
        private FullHttpResponse response;

        StubTransaction(FullHttpRequest request, String referrer) {
            super(true, false);
            this.request = request;
            if (referrer != null) {
                request.headers().set("Referer", referrer);
            }
            Session session = mock(Session.class);
            when(session.isWhatIfMode()).thenReturn(false);
            setSession(session);
        }

        @Override
        public IpAddress getOriginalClientIP() {
            return null;
        }

        @Override
        public boolean isPreview() {
            return false;
        }

        @Override
        public FullHttpRequest getRequest() {
            return request;
        }

        @Override
        public FullHttpResponse getResponse() {
            return response;
        }

        @Override
        protected void doSetHttpRequest(FullHttpRequest httpRequest) {
            this.request = httpRequest;
        }

        @Override
        protected void doSetHttpResponse(FullHttpResponse httpResponse) {
            this.response = httpResponse;
        }
    }

    private void assertAllowedTwitchKpsdkRequest(HttpsShieldMode mode, String url, String secFetchDest,
                                                 String referrer, String origin) {
        when(featureService.getHttpsShieldMode()).thenReturn(mode);
        Transaction tx = transaction(request(url), url, secFetchDest, "cross-site", referrer, origin, "*/*", null);
        assertTrue(processor.process(tx), "should allow " + url + " in " + mode);
        verify(tx, never()).block();
    }

    private FullHttpRequest request(String url) {
        return new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, url);
    }

    private Transaction transaction(FullHttpRequest request, String url, String secFetchDest, String secFetchSite,
                                    String referrer, String origin, String accept, String xRequestedWith) {
        Transaction tx = mock(Transaction.class);
        when(tx.isResponse()).thenReturn(false);
        when(tx.getUrl()).thenReturn(url);
        when(tx.getRequest()).thenReturn(request);
        when(tx.getSecFetchDest()).thenReturn(secFetchDest);
        when(tx.getSecFetchSite()).thenReturn(secFetchSite);
        when(tx.getReferrer()).thenReturn(referrer);
        when(tx.getOrigin()).thenReturn(origin);
        when(tx.getAccept()).thenReturn(accept);
        when(tx.getXRequestedWith()).thenReturn(xRequestedWith);
        return tx;
    }

    private void assertEqualsValue(String expected, String actual) {
        org.junit.jupiter.api.Assertions.assertEquals(expected, actual);
    }
}
