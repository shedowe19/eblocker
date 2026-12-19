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
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.server;

import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.common.transaction.TransactionIdentifier;
import org.eblocker.server.http.security.XForwardedForResolver;
import org.eblocker.server.http.web.Request;

import java.net.InetSocketAddress;

public class HttpTransactionIdentifier implements TransactionIdentifier {
    private final String userAgent;
    private final IpAddress clientIP;

    public HttpTransactionIdentifier(Request request) {
        this(request, XForwardedForResolver.getDefault());
    }

    public HttpTransactionIdentifier(Request request, XForwardedForResolver resolver) {
        userAgent = request.getHeader("User-Agent");

        InetSocketAddress remoteAddress = request.getRemoteAddress();
        if (remoteAddress == null || remoteAddress.getAddress() == null) {
            throw new EblockerException("Could not get client IP address from request");
        }
        IpAddress remoteIp = IpAddress.of(remoteAddress.getAddress());
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        clientIP = resolver.resolve(remoteIp, xForwardedFor);
    }

    @Override
    public String getUserAgent() {
        return userAgent;
    }

    @Override
    public IpAddress getOriginalClientIP() {
        return clientIP;
    }
}
