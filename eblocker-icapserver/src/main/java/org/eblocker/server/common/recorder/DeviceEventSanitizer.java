package org.eblocker.server.common.recorder;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Normalises and bounds the allowlisted metadata fields of a device event.
 * Unknown or unsafe values are dropped rather than stored.
 */
public final class DeviceEventSanitizer {

    private static final int MAX_DOMAIN_LENGTH = 253;
    private static final int MAX_ANSWERS = 16;
    private static final long MAX_LATENCY_MS = 86_400_000L;
    private static final Set<String> QTYPE_ALLOWLIST = Set.of(
            "A", "AAAA", "CNAME", "MX", "TXT", "PTR", "NS", "SOA", "SRV", "HTTPS", "SVCB", "ANY");
    private static final Set<String> TRANSPORTS = Set.of("tcp", "udp", "quic");

    private DeviceEventSanitizer() {
    }

    /**
     * Extracts only the hostname/domain, never URL paths, queries or
     * credentials. Returns null if no safe domain can be determined.
     */
    public static String normalizeDomain(String value) {
        if (value == null) {
            return null;
        }
        String candidate = value.trim();
        if (candidate.isEmpty()) {
            return null;
        }
        if (candidate.contains("://")) {
            try {
                URI uri = URI.create(candidate);
                String host = uri.getHost();
                if (host == null || host.isBlank()) {
                    return null;
                }
                candidate = host;
            } catch (IllegalArgumentException e) {
                return null;
            }
        } else {
            int cut = firstIndexOf(candidate, "/?#");
            if (cut >= 0) {
                candidate = candidate.substring(0, cut);
            }
            int at = candidate.lastIndexOf('@');
            if (at >= 0) {
                candidate = candidate.substring(at + 1);
            }
            if (candidate.startsWith("[") && candidate.contains("]")) {
                candidate = candidate.substring(1, candidate.indexOf(']'));
            } else if (candidate.indexOf(':') > 0 && candidate.indexOf(':') == candidate.lastIndexOf(':')) {
                String port = candidate.substring(candidate.indexOf(':') + 1);
                if (port.chars().allMatch(Character::isDigit)) {
                    candidate = candidate.substring(0, candidate.indexOf(':'));
                }
            }
        }
        candidate = candidate.trim().toLowerCase(Locale.ROOT);
        while (candidate.startsWith(".")) {
            candidate = candidate.substring(1);
        }
        while (candidate.endsWith(".")) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        if (candidate.isEmpty() || candidate.length() > MAX_DOMAIN_LENGTH) {
            return null;
        }
        for (int i = 0; i < candidate.length(); i++) {
            char c = candidate.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '-' || c == '_' || c == ':';
            if (!allowed) {
                return null;
            }
        }
        return candidate;
    }

    private static int firstIndexOf(String value, String chars) {
        for (int i = 0; i < value.length(); i++) {
            if (chars.indexOf(value.charAt(i)) >= 0) {
                return i;
            }
        }
        return -1;
    }

    public static String normalizeQtype(String value) {
        String token = token(value, 16);
        if (token == null) {
            return null;
        }
        String upper = token.toUpperCase(Locale.ROOT);
        return QTYPE_ALLOWLIST.contains(upper) ? upper : null;
    }

    public static List<String> normalizeAnswers(List<String> answers) {
        if (answers == null || answers.isEmpty()) {
            return null;
        }
        List<String> result = new ArrayList<>();
        for (String answer : answers) {
            if (result.size() >= MAX_ANSWERS) {
                break;
            }
            String token = token(answer, 64);
            if (token != null) {
                result.add(token);
            }
        }
        return result.isEmpty() ? null : Collections.unmodifiableList(result);
    }

    public static Integer normalizePort(Integer port) {
        if (port == null || port < 1 || port > 65535) {
            return null;
        }
        return port;
    }

    public static String normalizeTransport(String transport) {
        String token = token(transport, 16);
        if (token == null) {
            return null;
        }
        String lower = token.toLowerCase(Locale.ROOT);
        return TRANSPORTS.contains(lower) ? lower : null;
    }

    public static Integer normalizeIpVersion(Integer ipVersion) {
        if (ipVersion == null) {
            return null;
        }
        return ipVersion == 4 || ipVersion == 6 ? ipVersion : null;
    }

    public static Long normalizeLatency(Long latencyMs) {
        if (latencyMs == null || latencyMs < 0 || latencyMs > MAX_LATENCY_MS) {
            return null;
        }
        return latencyMs;
    }

    public static String token(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > maxLength) {
            return null;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-' || c == ':';
            if (!allowed) {
                return null;
            }
        }
        return trimmed;
    }

    public static String text(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > maxLength) {
            return null;
        }
        StringBuilder sanitized = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c >= 0x20 && c != 0x7f) {
                sanitized.append(c);
            }
        }
        if (sanitized.length() == 0) {
            return null;
        }
        return sanitized.toString();
    }

    public static String normalizeDecision(String value) {
        String token = token(value, 64);
        return token != null ? token.toLowerCase(Locale.ROOT) : null;
    }
}
