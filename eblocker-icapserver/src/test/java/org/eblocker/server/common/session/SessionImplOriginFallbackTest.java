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
package org.eblocker.server.common.session;

import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

class SessionImplOriginFallbackTest {

    @Test
    void incrementBlockedAdsFallsBackToOriginHeader() {
        SessionImpl session = new SessionImpl("session-1234", "ua", IpAddress.parse("192.168.0.10"), "device:001122334455", 1, null);
        PageContext pageContext = session.createPageContext(null, "https://origin.example/page");
        Transaction transaction = Mockito.mock(Transaction.class);
        when(transaction.getReferrer()).thenReturn(null);
        when(transaction.getUrl()).thenReturn("https://ads.example/script.js");
        FullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "https://ads.example/script.js");
        request.headers().set("Origin", "https://origin.example");
        when(transaction.getRequest()).thenReturn(request);

        session.incrementBlockedAds(transaction);

        assertEquals(1, session.getBlockedAds());
        assertEquals(1, pageContext.getBlockedAds());
        assertEquals(0, pageContext.getBlockedTrackings());
    }

    @Test
    void incrementBlockedTrackingsFallsBackToOriginOnlyRefererAndOriginHeader() {
        SessionImpl session = new SessionImpl("session-5678", "ua", IpAddress.parse("192.168.0.11"), "device:001122334466", 1, null);
        PageContext pageContext = session.createPageContext(null, "https://origin.example/page");
        Transaction refererTransaction = Mockito.mock(Transaction.class);
        when(refererTransaction.getReferrer()).thenReturn("https://origin.example");
        when(refererTransaction.getUrl()).thenReturn("https://tracker.example/pixel.gif");
        session.incrementBlockedTrackings(refererTransaction);
        assertEquals(1, pageContext.getBlockedTrackings());

        Transaction originTransaction = Mockito.mock(Transaction.class);
        when(originTransaction.getReferrer()).thenReturn(null);
        when(originTransaction.getUrl()).thenReturn("https://tracker.example/beacon");
        FullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST, "https://tracker.example/beacon");
        request.headers().set("Origin", "https://origin.example");
        when(originTransaction.getRequest()).thenReturn(request);
        session.incrementBlockedTrackings(originTransaction);
        assertEquals(2, pageContext.getBlockedTrackings());
        assertEquals(0, pageContext.getBlockedAds());
    }
}
