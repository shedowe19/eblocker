package org.eblocker.server.http.service;

import com.google.common.net.InetAddresses;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.validation.NetworkConfigurationValidator;
import org.eblocker.server.common.util.UrlUtils;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Locale;

/**
 * Strict endpoint validation shared by the endpoint API, preflight and client
 * configuration rendering. Accepts an IPv4 literal, an IPv6 literal (bare or
 * bracketed; normalized to the canonical bare address) or a bare DNS name;
 * schemes, ports, paths, whitespace and IPv6 zone identifiers are rejected.
 * IPv6 endpoints are rendered as {@code [addr]:51820}.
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
        if (host.contains("/") || host.contains("%")
                || host.contains("@") || host.contains("?") || host.contains("#")) {
            throw new IllegalArgumentException("WireGuard endpoint host is invalid.");
        }
        String ipv6Candidate = host;
        if (ipv6Candidate.startsWith("[") || ipv6Candidate.endsWith("]")) {
            if (!ipv6Candidate.startsWith("[") || !ipv6Candidate.endsWith("]")) {
                throw new IllegalArgumentException("WireGuard endpoint host is invalid.");
            }
            ipv6Candidate = ipv6Candidate.substring(1, ipv6Candidate.length() - 1);
            if (ipv6Candidate.isEmpty() || ipv6Candidate.contains("[") || ipv6Candidate.contains("]")) {
                throw new IllegalArgumentException("WireGuard endpoint host is invalid.");
            }
        }
        String ipv6 = normalizeIpv6LiteralOrNull(ipv6Candidate);
        if (ipv6 != null) {
            return ipv6;
        }
        if (host.contains(":") || host.contains("[") || host.contains("]")) {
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

    private static String normalizeIpv6LiteralOrNull(String candidate) {
        if (candidate == null || candidate.indexOf(':') < 0
                || candidate.contains("[") || candidate.contains("]") || candidate.contains("%")) {
            return null;
        }
        try {
            InetAddress parsed = InetAddresses.forString(candidate);
            if (!(parsed instanceof Inet6Address)) {
                return null;
            }
            return InetAddresses.toAddrString(parsed);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String formatEndpointHost(String host) {
        if (host != null && host.indexOf(':') >= 0) {
            return "[" + host + "]";
        }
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
