/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.service;

import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.http.security.XForwardedForResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class HttpTransactionIdentifierTest {

    @Test
    public void spoofedXForwardedForFromUntrustedRemoteIgnored() {
        HttpRequest request = requestWithHeaders("198.51.100.5");
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request, IpAddress.parse("203.0.113.10"));
        assertEquals(IpAddress.parse("203.0.113.10"), identifier.getOriginalClientIP());
    }

    @Test
    public void xForwardedForFromTrustedProxyHonored() {
        HttpRequest request = requestWithHeaders("203.0.113.5");
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request, IpAddress.parse("127.0.0.1"));
        assertEquals(IpAddress.parse("203.0.113.5"), identifier.getOriginalClientIP());
    }

    @Test
    public void multiHopChainResolved() {
        HttpRequest request = requestWithHeaders("203.0.113.5, 10.1.2.3");
        XForwardedForResolver resolver = new XForwardedForResolver("127.0.0.0/8, 10.0.0.0/8");
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request, IpAddress.parse("127.0.0.1"), resolver);
        assertEquals(IpAddress.parse("203.0.113.5"), identifier.getOriginalClientIP());
    }

    @Test
    public void multipleXForwardedForHeadersResolved() {
        HttpRequest request = requestWithHeaders("203.0.113.5", "10.1.2.3");
        XForwardedForResolver resolver = new XForwardedForResolver("127.0.0.0/8, 10.0.0.0/8");
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request, IpAddress.parse("127.0.0.1"), resolver);
        assertEquals(IpAddress.parse("203.0.113.5"), identifier.getOriginalClientIP());
    }

    @Test
    public void malformedXForwardedForFallsBackToRemoteAddress() {
        HttpRequest request = requestWithHeaders("203.0.113.5, invalid");
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request, IpAddress.parse("127.0.0.1"));
        assertEquals(IpAddress.parse("127.0.0.1"), identifier.getOriginalClientIP());
    }

    @Test
    public void noXForwardedForUsesRemoteAddress() {
        HttpRequest request = requestWithHeaders();
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request, IpAddress.parse("203.0.113.10"));
        assertEquals(IpAddress.parse("203.0.113.10"), identifier.getOriginalClientIP());
    }

    private HttpRequest requestWithHeaders(String... forwardedFor) {
        DefaultFullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");
        for (String value : forwardedFor) {
            request.headers().add("X-Forwarded-For", value);
        }
        return request;
    }
}
