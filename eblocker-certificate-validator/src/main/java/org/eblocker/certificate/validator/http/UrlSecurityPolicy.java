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

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.Arrays;

/**
 * Basic SSRF protection for URLs used to download revocation information (OCSP / CRL).
 * Only HTTP(S) URLs whose host resolves exclusively to public addresses are allowed.
 */
public class UrlSecurityPolicy {

    public static final String ALLOW_PRIVATE_PROPERTY = "certificate.validator.ocsp.allowPrivate";

    private final boolean allowPrivate;
    private final HostResolver hostResolver;

    public UrlSecurityPolicy() {
        this(Boolean.parseBoolean(System.getProperty(ALLOW_PRIVATE_PROPERTY, "false")));
    }

    public UrlSecurityPolicy(boolean allowPrivate) {
        this(allowPrivate, InetAddress::getAllByName);
    }

    UrlSecurityPolicy(boolean allowPrivate, HostResolver hostResolver) {
        this.allowPrivate = allowPrivate;
        this.hostResolver = hostResolver;
    }

    public URL validate(String urlString) throws MalformedURLException {
        return validate(new URL(urlString));
    }

    public URL validate(URL url) throws MalformedURLException {
        resolveAllowed(url);
        return url;
    }

    public InetAddress[] resolveAllowed(URL url) throws MalformedURLException {
        String protocol = url.getProtocol();
        if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) {
            throw new MalformedURLException("unsupported URL protocol: " + protocol);
        }
        String host = url.getHost();
        if (host == null || host.isEmpty()) {
            throw new MalformedURLException("missing host in URL: " + url);
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        InetAddress[] addresses;
        try {
            addresses = hostResolver.resolve(host);
        } catch (UnknownHostException e) {
            throw new MalformedURLException("cannot resolve host " + host + " of URL " + url);
        }
        if (addresses == null || addresses.length == 0) {
            throw new MalformedURLException("cannot resolve host " + host + " of URL " + url);
        }
        if (!allowPrivate) {
            for (InetAddress address : addresses) {
                if (isDisallowedAddress(address)) {
                    throw new MalformedURLException("URL " + url + " resolves to disallowed address " + address.getHostAddress());
                }
            }
        }
        return addresses;
    }

    public static boolean isDisallowedAddress(InetAddress address) {
        if (address == null) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            return isDisallowedIPv4(bytes);
        }
        if (bytes.length == 16) {
            return isDisallowedIPv6(bytes, address);
        }
        return true;
    }

    private static boolean isDisallowedIPv4(byte[] bytes) {
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        if (first == 0 || first == 10 || first == 127) {
            return true;
        }
        if (first == 169 && second == 254) {
            return true;
        }
        if (first == 172 && (second & 0xf0) == 16) {
            return true;
        }
        if (first == 192 && second == 168) {
            return true;
        }
        if (first == 100 && (second & 0xc0) == 64) {
            return true;
        }
        return first >= 224;
    }

    private static boolean isDisallowedIPv6(byte[] bytes, InetAddress address) {
        // IPv4-mapped IPv6 addresses (::ffff:a.b.c.d)
        boolean ipv4Mapped = true;
        for (int i = 0; i < 10; ++i) {
            if (bytes[i] != 0) {
                ipv4Mapped = false;
                break;
            }
        }
        if (ipv4Mapped && (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff) {
            return isDisallowedIPv4(Arrays.copyOfRange(bytes, 12, 16));
        }
        // IPv4-compatible IPv6 addresses (::a.b.c.d), excluding :: and ::1 which are rejected below anyway
        boolean ipv4Compatible = true;
        for (int i = 0; i < 12; ++i) {
            if (bytes[i] != 0) {
                ipv4Compatible = false;
                break;
            }
        }
        if (ipv4Compatible && (bytes[12] != 0 || bytes[13] != 0 || bytes[14] != 0 || bytes[15] != 0)) {
            return isDisallowedIPv4(Arrays.copyOfRange(bytes, 12, 16));
        }
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        int first = bytes[0] & 0xff;
        if ((first & 0xfe) == 0xfc) {
            // fc00::/7 unique local addresses
            return true;
        }
        if (first == 0xfe && (bytes[1] & 0xc0) == 0x80) {
            // fe80::/10 link-local addresses
            return true;
        }
        return first == 0xff;
    }
}
