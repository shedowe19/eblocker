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
package org.eblocker.server.http.security;

import org.eblocker.server.common.data.IpAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/**
 * Resolves the original client address from an X-Forwarded-For header, but only trusts
 * the header if the direct peer is a configured trusted proxy. All other cases fall back
 * to the socket's remote address.
 */
public class XForwardedForResolver {

    private static final Logger LOG = LoggerFactory.getLogger(XForwardedForResolver.class);

    public static final String TRUSTED_PROXIES_PROPERTY = "http.trusted.proxies";
    public static final String DEFAULT_TRUSTED_PROXIES = "127.0.0.0/8, ::1";

    private static final String CONFIGURATION_RESOURCE = "configuration.properties";
    private static volatile XForwardedForResolver defaultResolver;

    private final List<Cidr> trustedProxies;

    public XForwardedForResolver(String trustedProxiesConfig) {
        String config = trustedProxiesConfig == null || trustedProxiesConfig.trim().isEmpty()
                ? DEFAULT_TRUSTED_PROXIES
                : trustedProxiesConfig;
        List<Cidr> parsedProxies = new ArrayList<>();
        for (String entry : config.split(",")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                parsedProxies.add(Cidr.parse(trimmed));
            } catch (RuntimeException e) {
                LOG.warn("Ignoring invalid trusted proxy entry '{}': {}", trimmed, e.getMessage());
            }
        }
        this.trustedProxies = Collections.unmodifiableList(parsedProxies);
    }

    public static XForwardedForResolver getDefault() {
        XForwardedForResolver resolver = defaultResolver;
        if (resolver == null) {
            synchronized (XForwardedForResolver.class) {
                resolver = defaultResolver;
                if (resolver == null) {
                    resolver = new XForwardedForResolver(loadTrustedProxiesProperty());
                    defaultResolver = resolver;
                }
            }
        }
        return resolver;
    }

    private static String loadTrustedProxiesProperty() {
        Properties properties = new Properties();
        try (InputStream in = XForwardedForResolver.class.getClassLoader().getResourceAsStream(CONFIGURATION_RESOURCE)) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException e) {
            LOG.warn("Failed to load {} from {}, using default {}", TRUSTED_PROXIES_PROPERTY, CONFIGURATION_RESOURCE, DEFAULT_TRUSTED_PROXIES, e);
            return DEFAULT_TRUSTED_PROXIES;
        }
        String localConfigurationPath = properties.getProperty("localConfiguration.path");
        if (localConfigurationPath != null) {
            File localConfiguration = new File(localConfigurationPath);
            if (localConfiguration.isFile()) {
                Properties localProperties = new Properties();
                try (InputStream in = new FileInputStream(localConfiguration)) {
                    localProperties.load(in);
                    properties.putAll(localProperties);
                } catch (IOException e) {
                    LOG.warn("Failed to load local configuration from {}", localConfigurationPath, e);
                }
            }
        }
        return properties.getProperty(TRUSTED_PROXIES_PROPERTY, DEFAULT_TRUSTED_PROXIES);
    }

    public IpAddress resolve(IpAddress remoteAddress, String xForwardedFor) {
        if (remoteAddress == null || !isTrustedProxy(remoteAddress)) {
            return remoteAddress;
        }
        if (xForwardedFor == null) {
            return remoteAddress;
        }
        String[] parts = xForwardedFor.split(",", -1);
        List<IpAddress> chain = new ArrayList<>(parts.length);
        for (String part : parts) {
            try {
                chain.add(parseIpAddress(part.trim()));
            } catch (RuntimeException e) {
                LOG.debug("Ignoring malformed X-Forwarded-For header '{}': {}", xForwardedFor, e.getMessage());
                return remoteAddress;
            }
        }
        for (int i = chain.size() - 1; i >= 0; --i) {
            IpAddress address = chain.get(i);
            if (!isTrustedProxy(address)) {
                return address;
            }
        }
        return chain.get(0);
    }

    public boolean isTrustedProxy(IpAddress address) {
        if (address == null) {
            return false;
        }
        for (Cidr cidr : trustedProxies) {
            if (cidr.matches(address)) {
                return true;
            }
        }
        return false;
    }

    private static IpAddress parseIpAddress(String value) {
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("empty IP address");
        }
        if (value.startsWith("[") || value.endsWith("]") || value.contains("%")) {
            throw new IllegalArgumentException("invalid IP address: " + value);
        }
        if (value.indexOf(':') >= 0) {
            if (!value.matches("[0-9a-fA-F:]+")) {
                throw new IllegalArgumentException("invalid IPv6 address: " + value);
            }
            try {
                return IpAddress.of(InetAddress.getByName(value));
            } catch (UnknownHostException | RuntimeException e) {
                throw new IllegalArgumentException("invalid IPv6 address: " + value, e);
            }
        }
        if (!value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            throw new IllegalArgumentException("invalid IPv4 address: " + value);
        }
        return IpAddress.parse(value);
    }

    private static class Cidr {
        private final byte[] network;
        private final int prefixLength;

        private Cidr(byte[] network, int prefixLength) {
            this.network = network;
            this.prefixLength = prefixLength;
        }

        static Cidr parse(String value) {
            int slash = value.indexOf('/');
            String addressPart = slash >= 0 ? value.substring(0, slash) : value;
            IpAddress address = parseIpAddress(addressPart);
            byte[] bytes = address.getAddress();
            int maxPrefix = bytes.length * 8;
            int prefix;
            if (slash >= 0) {
                String prefixPart = value.substring(slash + 1);
                if (!prefixPart.matches("[0-9]{1,3}")) {
                    throw new IllegalArgumentException("invalid CIDR prefix: " + value);
                }
                prefix = Integer.parseInt(prefixPart);
            } else {
                prefix = maxPrefix;
            }
            if (prefix < 0 || prefix > maxPrefix) {
                throw new IllegalArgumentException("invalid CIDR prefix length: " + value);
            }
            return new Cidr(bytes, prefix);
        }

        boolean matches(IpAddress address) {
            byte[] candidate = address.getAddress();
            if (candidate.length != network.length) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            for (int i = 0; i < fullBytes; ++i) {
                if (candidate[i] != network[i]) {
                    return false;
                }
            }
            int remainingBits = prefixLength % 8;
            if (remainingBits == 0) {
                return true;
            }
            int mask = (0xff << (8 - remainingBits)) & 0xff;
            return (candidate[fullBytes] & mask) == (network[fullBytes] & mask);
        }
    }
}
