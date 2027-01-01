package org.eblocker.server.common.data.dns;

import com.google.common.net.InetAddresses;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class LocalDnsZoneValidator {
    public static final String ERROR_INVALID_ZONE = "LOCAL_ZONE_INVALID_ZONE";
    public static final String ERROR_DUPLICATE = "LOCAL_ZONE_DUPLICATE";
    public static final String ERROR_INVALID_TARGET = "LOCAL_ZONE_INVALID_TARGET";
    public static final String ERROR_TARGET_NOT_ALLOWED = "LOCAL_ZONE_TARGET_NOT_ALLOWED";
    public static final String ERROR_TARGET_OWN_ADDRESS = "LOCAL_ZONE_TARGET_OWN_ADDRESS";
    public static final String ERROR_TARGET_LOOPBACK_SERVICE = "LOCAL_ZONE_TARGET_LOOPBACK_SERVICE";
    public static final String ERROR_INTERFACE_REQUIRED = "LOCAL_ZONE_INTERFACE_REQUIRED";
    public static final String ERROR_INTERFACE_NOT_ALLOWED = "LOCAL_ZONE_INTERFACE_NOT_ALLOWED";
    public static final String ERROR_INVALID_INTERFACE = "LOCAL_ZONE_INVALID_INTERFACE";
    public static final String ERROR_INVALID_PORT = "LOCAL_ZONE_INVALID_PORT";
    public static final String ERROR_INVALID_DESCRIPTION = "LOCAL_ZONE_INVALID_DESCRIPTION";
    public static final String ERROR_INVALID_RULE = "LOCAL_ZONE_INVALID_RULE";
    public static final String ERROR_NOT_FOUND = "LOCAL_ZONE_NOT_FOUND";
    public static final String ERROR_INVALID_QUERY_NAME = "LOCAL_ZONE_INVALID_QUERY_NAME";
    public static final String ERROR_INVALID_QUERY_TYPE = "LOCAL_ZONE_INVALID_QUERY_TYPE";
    public static final String ERROR_INVALID_REQUEST = "LOCAL_ZONE_INVALID_REQUEST";

    private static final int MAX_ZONE_LENGTH = 253;
    private static final int MAX_DESCRIPTION_LENGTH = 200;
    private static final Pattern INTERFACE_PATTERN = Pattern.compile("[A-Za-z0-9_.-]{1,15}");
    private static final Set<Integer> RESERVED_LOOPBACK_PORTS = Set.of(
            53, 80, 443, 1194, 1344, 3000, 3001, 3002, 3003, 3004,
            3128, 3130, 3132, 3140, 3443, 5300, 5354, 5355, 6379, 7443,
            7777, 9000, 9051, 9053, 12346, 12347
    );

    private LocalDnsZoneValidator() {
    }

    public static List<LocalDnsZone> validateAndNormalize(List<LocalDnsZone> zones, Collection<String> ownIpAddresses) {
        if (zones == null) {
            return Collections.emptyList();
        }
        Set<String> ownIps = normalizeOwnIps(ownIpAddresses);
        Set<String> seenZones = new HashSet<>();
        List<LocalDnsZone> result = new ArrayList<>(zones.size());
        for (int i = 0; i < zones.size(); i++) {
            LocalDnsZone zone = zones.get(i);
            if (zone == null) {
                throw new LocalDnsZoneValidationException(ERROR_INVALID_RULE, "rule at index " + i + " is null");
            }
            LocalDnsZone normalized = validateAndNormalize(zone, ownIps);
            if (!seenZones.add(normalized.getZone())) {
                throw new LocalDnsZoneValidationException(ERROR_DUPLICATE,
                        "zone " + normalized.getZone() + " is configured more than once");
            }
            result.add(normalized);
        }
        return result;
    }

    public static LocalDnsZone validateAndNormalize(LocalDnsZone rule, Collection<String> ownIpAddresses) {
        if (rule == null) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_RULE, "rule is required");
        }
        return validateAndNormalize(rule, normalizeOwnIps(ownIpAddresses));
    }

    private static LocalDnsZone validateAndNormalize(LocalDnsZone rule, Set<String> ownIps) {
        String zone = normalizeZone(rule.getZone());
        int port = rule.getPort();
        if (port < 1 || port > 65535) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_PORT,
                    "port for zone " + zone + " must be between 1 and 65535");
        }
        String rawTarget = rule.getTargetAddress();
        if (rawTarget == null || rawTarget.trim().isEmpty()) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_TARGET,
                    "target address for zone " + zone + " is required");
        }
        String targetText = rawTarget.trim();
        InetAddress parsed;
        try {
            parsed = InetAddresses.forString(targetText);
        } catch (IllegalArgumentException e) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_TARGET,
                    "target address for zone " + zone + " is not a valid IP address");
        }
        if (targetText.contains(":") && parsed instanceof Inet4Address) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_TARGET,
                    "IPv4-mapped IPv6 target addresses are not allowed");
        }
        byte[] bytes = parsed.getAddress();
        boolean ipv6 = bytes.length == 16;
        boolean loopback = parsed.isLoopbackAddress();
        boolean linkLocal = ipv6 && isIPv6LinkLocal(bytes);
        boolean allowed;
        if (ipv6) {
            allowed = loopback || linkLocal || isIPv6UniqueLocal(bytes);
        } else {
            allowed = loopback || isIPv4Private(bytes);
        }
        if (!allowed) {
            throw new LocalDnsZoneValidationException(ERROR_TARGET_NOT_ALLOWED,
                    "target address for zone " + zone + " must be an internal RFC1918, ULA, IPv6 link-local or loopback address");
        }
        String canonicalTarget = InetAddresses.toAddrString(parsed);
        if (ownIps.contains(canonicalTarget)) {
            throw new LocalDnsZoneValidationException(ERROR_TARGET_OWN_ADDRESS,
                    "target address for zone " + zone + " must not be an eBlocker address");
        }
        if (loopback && isReservedLoopbackPort(port)) {
            throw new LocalDnsZoneValidationException(ERROR_TARGET_LOOPBACK_SERVICE,
                    "target " + canonicalTarget + ":" + port + " is reserved for an eBlocker service");
        }
        String interfaceName = rule.getInterfaceName() == null ? null : rule.getInterfaceName().trim();
        if (interfaceName != null && interfaceName.isEmpty()) {
            interfaceName = null;
        }
        if (linkLocal) {
            if (interfaceName == null) {
                throw new LocalDnsZoneValidationException(ERROR_INTERFACE_REQUIRED,
                        "IPv6 link-local target for zone " + zone + " requires an interface");
            }
            if (!INTERFACE_PATTERN.matcher(interfaceName).matches()) {
                throw new LocalDnsZoneValidationException(ERROR_INVALID_INTERFACE,
                        "interface name for zone " + zone + " is invalid");
            }
        } else if (interfaceName != null) {
            throw new LocalDnsZoneValidationException(ERROR_INTERFACE_NOT_ALLOWED,
                    "interface is only allowed for IPv6 link-local targets (zone " + zone + ")");
        }
        String description = rule.getDescription();
        if (description != null) {
            if (description.trim().isEmpty()) {
                description = null;
            } else {
                if (description.length() > MAX_DESCRIPTION_LENGTH) {
                    throw new LocalDnsZoneValidationException(ERROR_INVALID_DESCRIPTION,
                            "description for zone " + zone + " is too long (maximum " + MAX_DESCRIPTION_LENGTH + " characters)");
                }
                for (int i = 0; i < description.length(); i++) {
                    char c = description.charAt(i);
                    if (c < 0x20 || c == 0x7f) {
                        throw new LocalDnsZoneValidationException(ERROR_INVALID_DESCRIPTION,
                                "description for zone " + zone + " contains control characters");
                    }
                }
            }
        }
        return new LocalDnsZone(rule.isEnabled(), zone, canonicalTarget, port, description,
                interfaceName, rule.isAllowTor(), rule.isAllowVpn());
    }

    public static String normalizeZone(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE, "zone is required");
        }
        String input = raw.trim();
        if (input.equals(".")) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE, "root zone is not allowed");
        }
        if (input.indexOf('*') >= 0) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE, "wildcards are not allowed in zones");
        }
        if (containsWhitespaceOrControl(input)) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE, "zone must not contain whitespace");
        }
        String name = input.toLowerCase(Locale.ROOT);
        if (name.startsWith(".")) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE, "zone must not start with a dot");
        }
        if (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.isEmpty() || name.endsWith(".")) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE, "zone must not contain empty labels");
        }
        if (name.length() > MAX_ZONE_LENGTH) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE,
                    "zone is too long (maximum " + MAX_ZONE_LENGTH + " characters)");
        }
        String[] labels = name.split("\\.", -1);
        for (String label : labels) {
            if (label.isEmpty()) {
                throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE, "zone must not contain empty labels");
            }
            if (label.length() > 63) {
                throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE,
                        "zone label is too long (maximum 63 characters)");
            }
            if (!isAsciiAlnum(label.charAt(0)) || !isAsciiAlnum(label.charAt(label.length() - 1))) {
                throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE,
                        "zone labels must start and end with a letter or digit");
            }
            for (int i = 1; i < label.length() - 1; i++) {
                char c = label.charAt(i);
                if (!isAsciiAlnum(c) && c != '-') {
                    throw new LocalDnsZoneValidationException(ERROR_INVALID_ZONE,
                            "zone contains invalid characters");
                }
            }
        }
        return name + ".";
    }

    public static String normalizeQueryName(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_QUERY_NAME, "query name is required");
        }
        String input = raw.trim();
        if (input.equals(".")) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_QUERY_NAME, "root query name is not allowed");
        }
        if (input.indexOf('*') >= 0) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_QUERY_NAME, "wildcards are not allowed in query names");
        }
        if (containsWhitespaceOrControl(input)) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_QUERY_NAME, "query name must not contain whitespace");
        }
        String name = input.toLowerCase(Locale.ROOT);
        if (name.startsWith(".")) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_QUERY_NAME, "query name must not start with a dot");
        }
        if (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.isEmpty() || name.endsWith(".")) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_QUERY_NAME, "query name must not contain empty labels");
        }
        if (name.length() > MAX_ZONE_LENGTH) {
            throw new LocalDnsZoneValidationException(ERROR_INVALID_QUERY_NAME, "query name is too long");
        }
        for (String label : name.split("\\.", -1)) {
            if (label.isEmpty() || label.length() > 63) {
                throw new LocalDnsZoneValidationException(ERROR_INVALID_QUERY_NAME, "query name contains an invalid label");
            }
            for (int i = 0; i < label.length(); i++) {
                char c = label.charAt(i);
                if (!isAsciiAlnum(c) && c != '-' && c != '_') {
                    throw new LocalDnsZoneValidationException(ERROR_INVALID_QUERY_NAME,
                            "query name contains invalid characters");
                }
            }
        }
        return name + ".";
    }

    public static boolean isSubdomain(String zone, String name) {
        String z = zone.endsWith(".") ? zone : zone + ".";
        String n = name.endsWith(".") ? name : name + ".";
        return n.equals(z) || n.endsWith("." + z);
    }

    public static boolean isReservedLoopbackPort(int port) {
        return RESERVED_LOOPBACK_PORTS.contains(port) || (port >= 5360 && port <= 5415);
    }

    private static Set<String> normalizeOwnIps(Collection<String> ownIpAddresses) {
        if (ownIpAddresses == null) {
            return Collections.emptySet();
        }
        Set<String> result = new HashSet<>();
        for (String own : ownIpAddresses) {
            if (own == null || own.trim().isEmpty()) {
                continue;
            }
            try {
                result.add(InetAddresses.toAddrString(InetAddresses.forString(own.trim())));
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed own address entries.
            }
        }
        return result;
    }

    private static boolean isIPv4Private(byte[] b) {
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        if (first == 10) {
            return true;
        }
        if (first == 172 && second >= 16 && second <= 31) {
            return true;
        }
        return first == 192 && second == 168;
    }

    private static boolean isIPv6UniqueLocal(byte[] b) {
        return (b[0] & 0xfe) == 0xfc;
    }

    private static boolean isIPv6LinkLocal(byte[] b) {
        return (b[0] & 0xff) == 0xfe && (b[1] & 0xc0) == 0x80;
    }

    private static boolean isAsciiAlnum(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }

    private static boolean containsWhitespaceOrControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c < 0x20 || c == 0x7f) {
                return true;
            }
        }
        return false;
    }
}
