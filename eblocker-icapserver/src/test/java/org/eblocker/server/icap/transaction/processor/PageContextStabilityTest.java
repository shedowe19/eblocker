/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.eblocker.server.icap.transaction.processor;

import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.page.PageContextStore;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PageContextStabilityTest {

    @Test
    public void preservesBlockedCounterOnSameOriginIframeAndXhrResponses() {
        PageContextStore store = new PageContextStore(100);
        PageContextProcessor processor = new PageContextProcessor(store);

        Session session = mock(Session.class);
        PageContext originCtx = new PageContext(null, "https://9to5mac.com", mock(IpAddress.class));
        when(session.createPageContext(any(), any())).thenReturn(originCtx);
        when(session.getPageContext("https://9to5mac.com/article")).thenReturn(originCtx);

        // 1. Top-level HTML navigation creates/resets context
        FullHttpRequest navReq = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "https://9to5mac.com/article");
        navReq.headers().set("Sec-Fetch-Dest", "document");
        Transaction navTx = mock(Transaction.class);
        when(navTx.getSession()).thenReturn(session);
        when(navTx.isRequest()).thenReturn(false);
        when(navTx.getUrl()).thenReturn("https://9to5mac.com/article");
        when(navTx.getRequest()).thenReturn(navReq);
        processor.process(navTx);

        // 2. 12 ads blocked during page load
        for (int i = 0; i < 12; i++) {
            originCtx.incrementBlockedAds("https://ad.example/slot" + i);
        }
        assertEquals(12, originCtx.getBlockedAds());

        // 3. Same-origin iframe & XHR responses must NOT reset counter
        FullHttpRequest iframeReq = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "https://9to5mac.com/embed/widget");
        iframeReq.headers().set("Sec-Fetch-Dest", "iframe");
        Transaction iframeTx = mock(Transaction.class);
        when(iframeTx.getSession()).thenReturn(session);
        when(iframeTx.isRequest()).thenReturn(false);
        when(iframeTx.getUrl()).thenReturn("https://9to5mac.com/embed/widget");
        when(iframeTx.getReferrer()).thenReturn("https://9to5mac.com/article");
        when(iframeTx.getRequest()).thenReturn(iframeReq);
        processor.process(iframeTx);

        FullHttpRequest xhrReq = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "https://9to5mac.com/wp-json/feed");
        xhrReq.headers().set("Sec-Fetch-Dest", "empty");
        Transaction xhrTx = mock(Transaction.class);
        when(xhrTx.getSession()).thenReturn(session);
        when(xhrTx.isRequest()).thenReturn(false);
        when(xhrTx.getUrl()).thenReturn("https://9to5mac.com/wp-json/feed");
        when(xhrTx.getReferrer()).thenReturn("https://9to5mac.com/article");
        when(xhrTx.getRequest()).thenReturn(xhrReq);
        processor.process(xhrTx);

        assertEquals(12, originCtx.getBlockedAds(), "Same-origin iframe/XHR must not reset blocked ad counter");

        // 4. Genuine new top-level navigation DOES reset the counter
        processor.process(navTx);
        assertEquals(0, originCtx.getBlockedAds());
    }

    @Test
    public void fallsBackToOriginHeaderWhenRefererIsStripped() {
        PageContextStore store = new PageContextStore(100);
        PageContextProcessor processor = new PageContextProcessor(store);

        Session session = mock(Session.class);
        PageContext originCtx = new PageContext(null, "https://adblock.turtlecute.org", mock(IpAddress.class));
        when(session.getPageContext("https://adblock.turtlecute.org")).thenReturn(originCtx);

        FullHttpRequest req = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST, "https://ads.example/ping");
        req.headers().set("Origin", "https://adblock.turtlecute.org");
        Transaction tx = mock(Transaction.class);
        when(tx.getSession()).thenReturn(session);
        when(tx.isRequest()).thenReturn(true);
        when(tx.getReferrer()).thenReturn(null);
        when(tx.getRequest()).thenReturn(req);

        processor.process(tx);
        verify(tx).setPageContext(originCtx);
    }

    @Test
    public void xRequestedWithAndSecFetchModePreventCounterReset() {
        PageContextStore store = new PageContextStore(100);
        PageContextProcessor processor = new PageContextProcessor(store);

        Session session = mock(Session.class);
        PageContext originCtx = new PageContext(null, "https://example.com", mock(IpAddress.class));
        when(session.createPageContext(any(), any())).thenReturn(originCtx);
        when(session.getPageContext("https://example.com/page")).thenReturn(originCtx);
        originCtx.incrementBlockedAds("https://ad.example/1");

        FullHttpRequest xhrReq = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "https://example.com/api");
        xhrReq.headers().set("X-Requested-With", "XMLHttpRequest");
        Transaction xhrTx = responseTransaction(session, "https://example.com/api", "https://example.com/page", xhrReq);
        processor.process(xhrTx);
        assertEquals(1, originCtx.getBlockedAds());

        FullHttpRequest navigateReq = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "https://example.com/page2");
        navigateReq.headers().set("Sec-Fetch-Mode", "navigate");
        Transaction navigateTx = responseTransaction(session, "https://example.com/page2", null, navigateReq);
        processor.process(navigateTx);
        assertEquals(0, originCtx.getBlockedAds());
    }

    private Transaction responseTransaction(Session session, String url, String referrer, FullHttpRequest request) {
        Transaction tx = mock(Transaction.class);
        when(tx.getSession()).thenReturn(session);
        when(tx.isRequest()).thenReturn(false);
        when(tx.getUrl()).thenReturn(url);
        when(tx.getReferrer()).thenReturn(referrer);
        when(tx.getRequest()).thenReturn(request);
        return tx;
    }
}
