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

import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.HttpsShieldMode;
import org.eblocker.server.common.data.WhiteListConfig;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HttpsShieldResponseProcessorTest {

    private FeatureServiceSubscriber featureService;
    private BaseURLs baseURLs;
    private HttpsShieldResponseProcessor processor;

    @BeforeEach
    public void setUp() {
        featureService = mock(FeatureServiceSubscriber.class);
        baseURLs = mock(BaseURLs.class);
        when(baseURLs.matchesAny(anyString())).thenReturn(false);
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        processor = new HttpsShieldResponseProcessor(featureService, baseURLs);
    }

    @Test
    public void offAndStandardModeKeepSetCookieHeaders() {
        for (HttpsShieldMode mode : new HttpsShieldMode[]{ HttpsShieldMode.OFF, HttpsShieldMode.STANDARD }) {
            when(featureService.getHttpsShieldMode()).thenReturn(mode);
            FullHttpResponse response = response();
            response.headers().add("Set-Cookie", "id=1");
            Transaction tx = transaction(response, "https://tracker.net/pixel", "cross-site");

            assertTrue(processor.process(tx));
            assertEqualsValue("id=1", response.headers().get("Set-Cookie"));
            verify(tx, never()).setHeadersChanged(anyBoolean());
        }
    }

    @Test
    public void strictRemovesAllSetCookieHeadersForThirdPartyResponses() {
        FullHttpResponse response = response();
        response.headers().add("Set-Cookie", "id=1; Path=/");
        response.headers().add("Set-Cookie", "track=2; Max-Age=3600");
        response.headers().add("Content-Type", "image/gif");
        Transaction tx = transaction(response, "https://tracker.net/pixel", "cross-site");

        assertTrue(processor.process(tx));

        assertFalse(response.headers().contains("Set-Cookie"));
        assertNull(response.headers().get("Set-Cookie"));
        assertEqualsValue("image/gif", response.headers().get("Content-Type"));
        verify(tx).setHeadersChanged(true);
    }

    @Test
    public void strictRemovesSetCookieCaseInsensitivelyUsingReferrerFallback() {
        FullHttpResponse response = response();
        response.headers().add("set-cookie", "id=1");
        response.headers().add("SET-COOKIE", "id=2");
        Transaction tx = mock(Transaction.class);
        when(tx.isRequest()).thenReturn(false);
        when(tx.getResponse()).thenReturn(response);
        when(tx.getUrl()).thenReturn("https://tracker.net/pixel");
        when(tx.getSecFetchDest()).thenReturn("image");
        when(tx.getReferrer()).thenReturn("https://news.example.com/");

        assertTrue(processor.process(tx));
        assertFalse(response.headers().contains("Set-Cookie"));
        verify(tx).setHeadersChanged(true);
    }

    @Test
    public void strictKeepsSetCookieForFirstPartyAndSameSiteResponses() {
        FullHttpResponse response = response();
        response.headers().add("Set-Cookie", "id=1");
        Transaction tx = mock(Transaction.class);
        when(tx.isRequest()).thenReturn(false);
        when(tx.getResponse()).thenReturn(response);
        when(tx.getUrl()).thenReturn("https://api.example.com/session");
        when(tx.getSecFetchDest()).thenReturn("empty");
        when(tx.getReferrer()).thenReturn("https://www.example.com/");

        assertTrue(processor.process(tx));
        assertEqualsValue("id=1", response.headers().get("Set-Cookie"));
        verify(tx, never()).setHeadersChanged(anyBoolean());
    }

    @Test
    public void strictFailsOpenWhenContextIsMissing() {
        FullHttpResponse response = response();
        response.headers().add("Set-Cookie", "id=1");
        Transaction tx = mock(Transaction.class);
        when(tx.isRequest()).thenReturn(false);
        when(tx.getResponse()).thenReturn(response);
        when(tx.getUrl()).thenReturn("https://tracker.net/pixel");

        assertTrue(processor.process(tx));
        assertEqualsValue("id=1", response.headers().get("Set-Cookie"));
        verify(tx, never()).setHeadersChanged(anyBoolean());
    }

    @Test
    public void strictKeepsSetCookieForMainDocumentNavigation() {
        FullHttpResponse response = response();
        response.headers().add("Set-Cookie", "session=1");
        Transaction tx = mock(Transaction.class);
        when(tx.isRequest()).thenReturn(false);
        when(tx.getResponse()).thenReturn(response);
        when(tx.getUrl()).thenReturn("https://tracker.net/landing");
        when(tx.getSecFetchSite()).thenReturn("cross-site");
        when(tx.getSecFetchDest()).thenReturn("document");

        assertTrue(processor.process(tx));
        assertEqualsValue("session=1", response.headers().get("Set-Cookie"));
    }

    @Test
    public void strictSkipsExcludedTransactions() {
        // Preview
        FullHttpResponse previewResponse = response();
        previewResponse.headers().add("Set-Cookie", "id=1");
        Transaction preview = transaction(previewResponse, "https://tracker.net/pixel", "cross-site");
        when(preview.isPreview()).thenReturn(true);
        assertTrue(processor.process(preview));
        assertEqualsValue("id=1", previewResponse.headers().get("Set-Cookie"));

        // Decision PASS
        FullHttpResponse passResponse = response();
        passResponse.headers().add("Set-Cookie", "id=1");
        Transaction pass = transaction(passResponse, "https://tracker.net/pixel", "cross-site");
        when(pass.getDecision()).thenReturn(Decision.PASS);
        assertTrue(processor.process(pass));
        assertEqualsValue("id=1", passResponse.headers().get("Set-Cookie"));

        // Page whitelist
        PageContext pageContext = mock(PageContext.class);
        when(pageContext.getWhiteListConfig()).thenReturn(new WhiteListConfig(true, false));
        FullHttpResponse whitelistResponse = response();
        whitelistResponse.headers().add("Set-Cookie", "id=1");
        Transaction whitelisted = transaction(whitelistResponse, "https://tracker.net/pixel", "cross-site");
        when(whitelisted.getPageContext()).thenReturn(pageContext);
        assertTrue(processor.process(whitelisted));
        assertEqualsValue("id=1", whitelistResponse.headers().get("Set-Cookie"));

        // eBlocker internal URL
        FullHttpResponse internalResponse = response();
        internalResponse.headers().add("Set-Cookie", "id=1");
        when(baseURLs.matchesAny("http://192.168.3.10:3443/api")).thenReturn(true);
        Transaction internal = transaction(internalResponse, "http://192.168.3.10:3443/api", "cross-site");
        assertTrue(processor.process(internal));
        assertEqualsValue("id=1", internalResponse.headers().get("Set-Cookie"));

        // Local host
        FullHttpResponse localResponse = response();
        localResponse.headers().add("Set-Cookie", "id=1");
        Transaction local = transaction(localResponse, "http://localhost/api", "cross-site");
        assertTrue(processor.process(local));
        assertEqualsValue("id=1", localResponse.headers().get("Set-Cookie"));
    }

    @Test
    public void responseWithoutSetCookieIsNotMarkedChanged() {
        FullHttpResponse response = response();
        response.headers().add("Content-Type", "text/javascript");
        Transaction tx = transaction(response, "https://tracker.net/lib.js", "cross-site");

        assertTrue(processor.process(tx));
        verify(tx, never()).setHeadersChanged(anyBoolean());
    }

    @Test
    public void requestTransactionAndMissingResponseAreIgnored() {
        Transaction request = mock(Transaction.class);
        when(request.isRequest()).thenReturn(true);
        assertTrue(processor.process(request));

        Transaction missingResponse = mock(Transaction.class);
        when(missingResponse.isRequest()).thenReturn(false);
        when(missingResponse.getResponse()).thenReturn(null);
        when(missingResponse.getUrl()).thenReturn("https://tracker.net/pixel");
        when(missingResponse.getSecFetchSite()).thenReturn("cross-site");
        assertTrue(processor.process(missingResponse));
        verify(missingResponse, never()).setHeadersChanged(anyBoolean());
    }

    private FullHttpResponse response() {
        return new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK);
    }

    private Transaction transaction(FullHttpResponse response, String url, String secFetchSite) {
        Transaction tx = mock(Transaction.class);
        when(tx.isRequest()).thenReturn(false);
        when(tx.getResponse()).thenReturn(response);
        when(tx.getUrl()).thenReturn(url);
        when(tx.getSecFetchSite()).thenReturn(secFetchSite);
        when(tx.getSecFetchDest()).thenReturn("image");
        return tx;
    }

    private void assertEqualsValue(String expected, String actual) {
        org.junit.jupiter.api.Assertions.assertEquals(expected, actual);
    }
}
