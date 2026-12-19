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
package org.eblocker.server.http.server;

import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.http.security.XForwardedForResolver;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.eblocker.server.http.web.Request;

import java.net.InetAddress;
import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

public class HttpTransactionIdentifierTest {

    @Test
    public void spoofedXForwardedForFromUntrustedRemoteIgnored() throws Exception {
        Request request = mockRequest("203.0.113.10", "198.51.100.5");
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request);
        assertEquals(IpAddress.parse("203.0.113.10"), identifier.getOriginalClientIP());
    }

    @Test
    public void xForwardedForFromTrustedProxyHonored() throws Exception {
        Request request = mockRequest("127.0.0.1", "203.0.113.5");
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request);
        assertEquals(IpAddress.parse("203.0.113.5"), identifier.getOriginalClientIP());
    }

    @Test
    public void multiHopChainResolved() throws Exception {
        Request request = mockRequest("127.0.0.1", "203.0.113.5, 10.1.2.3");
        XForwardedForResolver resolver = new XForwardedForResolver("127.0.0.0/8, 10.0.0.0/8");
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request, resolver);
        assertEquals(IpAddress.parse("203.0.113.5"), identifier.getOriginalClientIP());
    }

    @Test
    public void malformedXForwardedForFallsBackToRemoteAddress() throws Exception {
        Request request = mockRequest("127.0.0.1", "203.0.113.5, invalid");
        HttpTransactionIdentifier identifier = new HttpTransactionIdentifier(request);
        assertEquals(IpAddress.parse("127.0.0.1"), identifier.getOriginalClientIP());
    }

    @Test
    public void missingRemoteAddressRejected() {
        Request request = Mockito.mock(Request.class);
        Mockito.when(request.getHeader("X-Forwarded-For")).thenReturn("203.0.113.5");
        try {
            new HttpTransactionIdentifier(request);
            fail("Expected EblockerException");
        } catch (EblockerException e) {
            // expected
        }
    }

    private Request mockRequest(String remoteIp, String xForwardedFor) throws Exception {
        Request request = Mockito.mock(Request.class);
        InetSocketAddress remoteAddress = new InetSocketAddress(InetAddress.getByName(remoteIp), 12345);
        Mockito.when(request.getRemoteAddress()).thenReturn(remoteAddress);
        Mockito.when(request.getHeader("X-Forwarded-For")).thenReturn(xForwardedFor);
        Mockito.when(request.getHeader("User-Agent")).thenReturn("test-agent");
        return request;
    }
}
