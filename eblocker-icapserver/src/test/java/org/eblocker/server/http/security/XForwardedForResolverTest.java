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
package org.eblocker.server.http.security;

import org.eblocker.server.common.data.IpAddress;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class XForwardedForResolverTest {

    @Test
    public void untrustedRemoteIgnoresXForwardedFor() {
        XForwardedForResolver resolver = new XForwardedForResolver("127.0.0.0/8, ::1");
        IpAddress result = resolver.resolve(IpAddress.parse("203.0.113.10"), "198.51.100.5");
        assertEquals(IpAddress.parse("203.0.113.10"), result);
    }

    @Test
    public void trustedProxyHonored() {
        XForwardedForResolver resolver = new XForwardedForResolver("127.0.0.0/8, ::1");
        assertEquals(IpAddress.parse("203.0.113.5"), resolver.resolve(IpAddress.parse("127.0.0.1"), "203.0.113.5"));
        assertEquals(IpAddress.parse("203.0.113.5"), resolver.resolve(IpAddress.parse("::1"), "203.0.113.5"));
    }

    @Test
    public void multiHopChainUsesRightmostUntrustedAddress() {
        XForwardedForResolver resolver = new XForwardedForResolver("127.0.0.0/8, 10.0.0.0/8, ::1");
        IpAddress result = resolver.resolve(IpAddress.parse("127.0.0.1"), "203.0.113.5, 10.1.2.3, 10.4.5.6");
        assertEquals(IpAddress.parse("203.0.113.5"), result);
    }

    @Test
    public void malformedHeaderFallsBackToRemoteAddress() {
        XForwardedForResolver resolver = new XForwardedForResolver("127.0.0.0/8, ::1");
        for (String header : new String[]{
                "not-an-ip",
                "203.0.113.5,",
                ",203.0.113.5",
                "203.0.113.5, 1.2.3.999",
                "203.0.113.5:8080",
                "2001:db8:::1",
                ""
        }) {
            assertEquals(IpAddress.parse("127.0.0.1"), resolver.resolve(IpAddress.parse("127.0.0.1"), header), header);
        }
    }

    @Test
    public void cidrMatching() {
        XForwardedForResolver resolver = new XForwardedForResolver("172.16.0.0/12, 2001:db8::/32");
        assertTrue(resolver.isTrustedProxy(IpAddress.parse("172.16.0.1")));
        assertTrue(resolver.isTrustedProxy(IpAddress.parse("172.31.255.254")));
        assertFalse(resolver.isTrustedProxy(IpAddress.parse("172.32.0.1")));
        assertTrue(resolver.isTrustedProxy(IpAddress.parse("2001:db8:1::1")));
        assertFalse(resolver.isTrustedProxy(IpAddress.parse("2001:db9::1")));
    }

    @Test
    public void defaultConfigurationTrustsLoopbackOnly() {
        XForwardedForResolver resolver = new XForwardedForResolver(null);
        assertTrue(resolver.isTrustedProxy(IpAddress.parse("127.0.0.1")));
        assertTrue(resolver.isTrustedProxy(IpAddress.parse("127.255.255.254")));
        assertTrue(resolver.isTrustedProxy(IpAddress.parse("::1")));
        assertFalse(resolver.isTrustedProxy(IpAddress.parse("10.0.0.1")));
        assertFalse(resolver.isTrustedProxy(IpAddress.parse("203.0.113.10")));
    }

    @Test
    public void invalidConfigurationEntriesIgnored() {
        XForwardedForResolver resolver = new XForwardedForResolver("invalid, 10.0.0.0/8, 10.0.0.0/99");
        assertTrue(resolver.isTrustedProxy(IpAddress.parse("10.0.0.1")));
        assertFalse(resolver.isTrustedProxy(IpAddress.parse("127.0.0.1")));
        assertFalse(resolver.isTrustedProxy(null));
    }
}
