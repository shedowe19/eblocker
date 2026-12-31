package org.eblocker.server.http.service;

import org.eblocker.server.common.data.wireguard.Ipv4Cidr;
import org.eblocker.server.common.data.wireguard.Ipv6Cidr;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Validates and canonicalizes per-peer custom routing lists. Limits and
 * canonicalization follow the WireGuard experiment design: mixed IPv4/IPv6
 * CIDRs, canonical network form, stable-order deduplication, at most 64
 * entries and 4,096 input characters in total.
 *
 * Phase 2a renders IPv4 routes only, so CUSTOM requires at least one IPv4
 * CIDR until the IPv6 tunnel activates in Phase 2b.
 */
public final class WireGuardCustomRouteValidator {

    public static final int MAX_ENTRIES = 64;
    public static final int MAX_INPUT_CHARS = 4096;

    private WireGuardCustomRouteValidator() {
    }

    public static List<String> validateAndNormalize(WireGuardTunnelMode tunnelMode,
                                                    List<String> customAllowedIps) {
        if (tunnelMode == null) {
            throw new IllegalArgumentException("WireGuard tunnel mode is required.");
        }
        List<String> input = customAllowedIps == null ? List.of() : customAllowedIps;
        if (tunnelMode != WireGuardTunnelMode.CUSTOM) {
            if (!input.isEmpty()) {
                throw new IllegalArgumentException(
                        "Custom allowed IPs must be empty unless the tunnel mode is CUSTOM.");
            }
            return new ArrayList<>();
        }
        if (input.isEmpty()) {
            throw new IllegalArgumentException("CUSTOM routing requires at least one CIDR.");
        }
        if (input.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("CUSTOM routing supports at most " + MAX_ENTRIES + " entries.");
        }
        long totalChars = 0;
        boolean hasIpv4 = false;
        Set<String> canonical = new LinkedHashSet<>();
        for (String raw : input) {
            if (raw == null) {
                throw new IllegalArgumentException("CUSTOM routing entries must not be null.");
            }
            totalChars += raw.length();
            if (totalChars > MAX_INPUT_CHARS) {
                throw new IllegalArgumentException(
                        "CUSTOM routing exceeds " + MAX_INPUT_CHARS + " input characters.");
            }
            rejectControlCharacters(raw);
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("CUSTOM routing entries must not be empty.");
            }
            String normalized = canonicalize(trimmed);
            if (normalized.indexOf('.') >= 0) {
                hasIpv4 = true;
            }
            canonical.add(normalized);
        }
        if (canonical.isEmpty()) {
            throw new IllegalArgumentException("CUSTOM routing requires at least one CIDR.");
        }
        if (!hasIpv4) {
            throw new IllegalArgumentException(
                    "CUSTOM routing requires at least one IPv4 CIDR until the IPv6 tunnel is available.");
        }
        return new ArrayList<>(canonical);
    }

    /**
     * Canonicalizes a single IPv4 or IPv6 CIDR. Throws IllegalArgumentException
     * for malformed or non-CIDR input.
     */
    public static String canonicalize(String value) {
        if (value == null) {
            throw new IllegalArgumentException("CIDR is required.");
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("CIDR is required.");
        }
        rejectControlCharacters(trimmed);
        if (trimmed.indexOf(':') >= 0) {
            return Ipv6Cidr.parse(trimmed).toString();
        }
        return Ipv4Cidr.parse(trimmed).toString();
    }

    public static boolean isValidCidr(String value) {
        try {
            canonicalize(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Returns the canonical IPv4 entries of a validated mixed list. Used by
     * the Phase 2a renderer while IPv6 routing stays inert.
     */
    public static List<String> ipv4Entries(List<String> canonicalCidrs) {
        List<String> result = new ArrayList<>();
        if (canonicalCidrs == null) {
            return result;
        }
        for (String value : canonicalCidrs) {
            if (value != null && value.indexOf(':') < 0) {
                result.add(value);
            }
        }
        return result;
    }

    /**
     * Returns the canonical IPv6 entries of a validated mixed list (Phase 2b seam).
     */
    public static List<String> ipv6Entries(List<String> canonicalCidrs) {
        List<String> result = new ArrayList<>();
        if (canonicalCidrs == null) {
            return result;
        }
        for (String value : canonicalCidrs) {
            if (value != null && value.indexOf(':') >= 0) {
                result.add(value);
            }
        }
        return result;
    }

    private static void rejectControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c)) {
                throw new IllegalArgumentException("CIDR contains control characters.");
            }
        }
    }
}
