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
package org.eblocker.certificate.validator.http;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.MalformedURLException;
import java.net.URL;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UrlSecurityPolicyTest {

    private final UrlSecurityPolicy policy = new UrlSecurityPolicy(false);

    @Test
    void rejectsNonHttpProtocols() {
        assertThrows(MalformedURLException.class, () -> policy.validate("ftp://8.8.8.8/crl"));
        assertThrows(MalformedURLException.class, () -> policy.validate("file:///etc/passwd"));
        assertThrows(MalformedURLException.class, () -> policy.validate("gopher://8.8.8.8/"));
    }

    @Test
    void rejectsLocalAndPrivateIPv4Addresses() {
        String[] addresses = {
                "127.0.0.1", "127.1.2.3", "10.0.0.1", "172.16.0.1", "172.31.255.254",
                "192.168.0.1", "169.254.1.1", "0.0.0.0", "224.0.0.1", "239.255.255.255",
                "100.64.0.1"
        };
        for (String address : addresses) {
            assertThrows(MalformedURLException.class, () -> policy.validate("http://" + address + "/crl"),
                    "expected " + address + " to be rejected");
        }
    }

    @Test
    void rejectsLocalAndPrivateIPv6Addresses() {
        String[] addresses = {
                "[::1]", "[fe80::1]", "[fc00::1]", "[fd12:3456::1]", "[ff02::1]", "[::ffff:127.0.0.1]"
        };
        for (String address : addresses) {
            assertThrows(MalformedURLException.class, () -> policy.validate("http://" + address + "/crl"),
                    "expected " + address + " to be rejected");
        }
    }

    @Test
    void allowsPublicHttpAndHttpsAddresses() {
        assertDoesNotThrow(() -> policy.validate("http://8.8.8.8/crl"));
        assertDoesNotThrow(() -> policy.validate("https://1.1.1.1/ocsp"));
        assertDoesNotThrow(() -> policy.validate("http://[2001:4860:4860::8888]/crl"));
    }

    @Test
    void allowPrivateOverridePermitsLoopbackForTests() throws Exception {
        UrlSecurityPolicy allowPrivate = new UrlSecurityPolicy(true);
        assertDoesNotThrow(() -> allowPrivate.validate("http://127.0.0.1:18080/crl"));
        assertDoesNotThrow(() -> allowPrivate.validate("http://[::1]:18080/crl"));
        assertThrows(MalformedURLException.class, () -> allowPrivate.validate("ftp://127.0.0.1/crl"));
    }

    @Test
    void resolveAllowedReturnsAllValidatedAddresses() throws Exception {
        UrlSecurityPolicy policy = new UrlSecurityPolicy(false, host -> new InetAddress[]{
                InetAddress.getByName("8.8.8.8"),
                InetAddress.getByName("2001:4860:4860::8888")
        });

        InetAddress[] addresses = policy.resolveAllowed(new URL("http://crl.test/crl"));

        assertEquals(2, addresses.length);
        assertEquals("8.8.8.8", addresses[0].getHostAddress());
    }

    @Test
    void resolveAllowedRejectsMixedPublicAndPrivateAddresses() {
        UrlSecurityPolicy policy = new UrlSecurityPolicy(false, host -> new InetAddress[]{
                InetAddress.getByName("8.8.8.8"),
                InetAddress.getByName("10.0.0.1")
        });

        assertThrows(MalformedURLException.class, () -> policy.resolveAllowed(new URL("http://crl.test/crl")));
    }

    @Test
    void addressClassification() throws Exception {
        assertTrue(UrlSecurityPolicy.isDisallowedAddress(InetAddress.getByName("127.0.0.1")));
        assertTrue(UrlSecurityPolicy.isDisallowedAddress(InetAddress.getByName("10.1.2.3")));
        assertTrue(UrlSecurityPolicy.isDisallowedAddress(InetAddress.getByName("192.168.1.1")));
        assertTrue(UrlSecurityPolicy.isDisallowedAddress(InetAddress.getByName("169.254.1.1")));
        assertTrue(UrlSecurityPolicy.isDisallowedAddress(InetAddress.getByName("::1")));
        assertTrue(UrlSecurityPolicy.isDisallowedAddress(InetAddress.getByName("fc00::1")));
        assertTrue(UrlSecurityPolicy.isDisallowedAddress(InetAddress.getByName("ff02::1")));
        assertTrue(UrlSecurityPolicy.isDisallowedAddress(null));
    }
}
