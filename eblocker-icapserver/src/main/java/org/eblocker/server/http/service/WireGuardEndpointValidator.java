package org.eblocker.server.http.service;

import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.validation.NetworkConfigurationValidator;
import org.eblocker.server.common.util.UrlUtils;

import java.util.Locale;

/**
 * Strict endpoint validation shared by the endpoint API, preflight and client
 * configuration rendering. Phase 2a accepts an IPv4 literal or bare DNS name:
 * schemes, ports, paths, whitespace, IPv6 literals and zone identifiers are
 * rejected. IPv6 endpoint transport and its ip6tables allow rule are Phase 2b.
 */
final class WireGuardEndpointValidator {

    private WireGuardEndpointValidator() {
    }

    static WireGuardEndpointConfig normalize(WireGuardEndpointConfig config) {
        if (config == null || config.getType() == null) {
            throw new IllegalArgumentException("WireGuard endpoint type is required.");
        }
        if (config.getType() == WireGuardEndpointType.EBLOCKER_DYN_DNS) {
            return new WireGuardEndpointConfig(WireGuardEndpointType.EBLOCKER_DYN_DNS, null);
        }
        return new WireGuardEndpointConfig(config.getType(), requireValidHost(config.getHost(), config.getType()));
    }

    static String requireValidHost(String host, WireGuardEndpointType type) {
        if (host == null || host.isEmpty() || !host.equals(host.trim())) {
            throw new IllegalArgumentException("WireGuard endpoint host is invalid.");
        }
        if (host.contains(":") || host.contains("[") || host.contains("]")
                || host.contains("/") || host.contains("%")
                || host.contains("@") || host.contains("?") || host.contains("#")) {
            throw new IllegalArgumentException("WireGuard endpoint host is invalid.");
        }
        if (NetworkConfigurationValidator.isValidIPv4Address(host)) {
            return IpAddress.parse(host).toString();
        }
        if (type == WireGuardEndpointType.FIXED_IP) {
            // Accept a DNS name here too; the UI labels FIXED_IP as a literal
            // address, while the persisted contract allows either valid host.
            if (isValidDomainName(host)) {
                return host.toLowerCase(Locale.ROOT);
            }
            throw new IllegalArgumentException("WireGuard endpoint host is invalid.");
        }
        if (!isValidDomainName(host)) {
            throw new IllegalArgumentException("WireGuard endpoint host is invalid.");
        }
        return host.toLowerCase(Locale.ROOT);
    }

    static String formatEndpointHost(String host) {
        return host;
    }

    static boolean isValidDomainName(String host) {
        if (host == null || host.isEmpty() || !host.equals(host.trim())) {
            return false;
        }
        String domain = UrlUtils.findDomainInString(host, false);
        return host.equals(domain);
    }
}
