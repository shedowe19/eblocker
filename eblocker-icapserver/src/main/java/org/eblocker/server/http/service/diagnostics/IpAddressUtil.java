package org.eblocker.server.http.service.diagnostics;

import java.util.Arrays;
import java.util.Locale;

/**
 * IP/MAC parsing helpers for the diagnostics redaction engine. Does not use
 * name resolution (no DNS lookups, no network access).
 */
final class IpAddressUtil {
    private IpAddressUtil() {
    }

    static byte[] parseIpv4(String value) {
        if (value == null) {
            return null;
        }
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            String part = parts[i];
            if (part.isEmpty() || part.length() > 3) {
                return null;
            }
            for (int j = 0; j < part.length(); j++) {
                char c = part.charAt(j);
                if (c < '0' || c > '9') {
                    return null;
                }
            }
            int octet = Integer.parseInt(part);
            if (octet > 255) {
                return null;
            }
            bytes[i] = (byte) octet;
        }
        return bytes;
    }

    static String canonicalIpv4(byte[] bytes) {
        return (bytes[0] & 0xff) + "." + (bytes[1] & 0xff) + "." + (bytes[2] & 0xff) + "." + (bytes[3] & 0xff);
    }

    static boolean isIpv4Literal(String canonical) {
        return "0.0.0.0".equals(canonical) || "127.0.0.1".equals(canonical)
                || "255.255.255.0".equals(canonical) || "255.255.255.255".equals(canonical)
                || "255.255.0.0".equals(canonical) || "255.0.0.0".equals(canonical);
    }

    static boolean isIpv6Literal(String canonical) {
        return "::".equals(canonical) || "::1".equals(canonical);
    }

    /**
     * Parses an IPv6 address with optional zone identifier (%eth0), optional
     * bracketed IPv4-embedded forms and optional prefix suffix removed by the
     * caller. Returns 16 bytes or null.
     */
    static byte[] parseIpv6(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        int zone = text.indexOf('%');
        if (zone >= 0) {
            text = text.substring(0, zone);
        }
        if (text.isEmpty()) {
            return null;
        }
        String[] halves = splitCompression(text);
        if (halves == null) {
            return null;
        }
        int[] left = parseGroups(halves[0], halves[1] == null);
        int[] right = halves[1] == null ? new int[0] : parseGroups(halves[1], true);
        if (left == null || right == null) {
            return null;
        }
        int total = left.length + right.length;
        if (halves[1] == null) {
            if (total != 8) {
                return null;
            }
        } else if (total > 7) {
            return null;
        }
        int[] groups = new int[8];
        System.arraycopy(left, 0, groups, 0, left.length);
        System.arraycopy(right, 0, groups, 8 - right.length, right.length);
        byte[] bytes = new byte[16];
        for (int i = 0; i < 8; i++) {
            bytes[i * 2] = (byte) ((groups[i] >>> 8) & 0xff);
            bytes[i * 2 + 1] = (byte) (groups[i] & 0xff);
        }
        return bytes;
    }

    private static String[] splitCompression(String text) {
        int first = text.indexOf("::");
        if (first < 0) {
            return new String[]{text, null};
        }
        if (text.indexOf("::", first + 1) >= 0) {
            return null;
        }
        return new String[]{text.substring(0, first), text.substring(first + 2)};
    }

    /**
     * Parses colon-separated hexadecimal groups, with an embedded dotted IPv4
     * suffix allowed on the right side (or anywhere if allowIpv4).
     */
    private static int[] parseGroups(String part, boolean allowIpv4) {
        if (part.isEmpty()) {
            return new int[0];
        }
        String[] tokens = part.split(":", -1);
        int[] result = new int[16];
        int count = 0;
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            if (token.isEmpty()) {
                return null;
            }
            if (token.indexOf('.') >= 0) {
                if (!allowIpv4 || i != tokens.length - 1) {
                    return null;
                }
                byte[] ipv4 = parseIpv4(token);
                if (ipv4 == null || count + 2 > 8) {
                    return null;
                }
                result[count++] = ((ipv4[0] & 0xff) << 8) | (ipv4[1] & 0xff);
                result[count++] = ((ipv4[2] & 0xff) << 8) | (ipv4[3] & 0xff);
                continue;
            }
            if (token.length() > 4) {
                return null;
            }
            for (int j = 0; j < token.length(); j++) {
                if (Character.digit(token.charAt(j), 16) < 0) {
                    return null;
                }
            }
            if (count >= 8) {
                return null;
            }
            result[count++] = Integer.parseInt(token, 16);
        }
        return Arrays.copyOf(result, count);
    }

    static String canonicalIpv6(byte[] bytes) {
        int[] groups = new int[8];
        for (int i = 0; i < 8; i++) {
            groups[i] = ((bytes[i * 2] & 0xff) << 8) | (bytes[i * 2 + 1] & 0xff);
        }
        int bestStart = -1;
        int bestLength = 0;
        int currentStart = -1;
        int currentLength = 0;
        for (int i = 0; i < 8; i++) {
            if (groups[i] == 0) {
                if (currentStart < 0) {
                    currentStart = i;
                    currentLength = 1;
                } else {
                    currentLength++;
                }
            } else {
                if (currentLength > bestLength) {
                    bestStart = currentStart;
                    bestLength = currentLength;
                }
                currentStart = -1;
                currentLength = 0;
            }
        }
        if (currentLength > bestLength) {
            bestStart = currentStart;
            bestLength = currentLength;
        }
        if (bestLength < 2) {
            bestStart = -1;
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (i == bestStart) {
                builder.append("::");
                i += bestLength - 1;
                continue;
            }
            if (builder.length() > 0 && builder.charAt(builder.length() - 1) != ':') {
                builder.append(':');
            }
            builder.append(Integer.toHexString(groups[i]));
        }
        return builder.length() == 0 ? "::" : builder.toString();
    }

    static String ipv4SubnetKey(byte[] bytes) {
        return "v4:" + (bytes[0] & 0xff) + "." + (bytes[1] & 0xff) + "." + (bytes[2] & 0xff) + ".0/24";
    }

    static String ipv6SubnetKey(byte[] bytes) {
        byte[] prefix = new byte[16];
        System.arraycopy(bytes, 0, prefix, 0, 8);
        return "v6:" + canonicalIpv6(prefix) + "/64";
    }

    static boolean isIpv4NetworkAddress(byte[] bytes, int prefix) {
        if (prefix < 0 || prefix > 32) {
            return false;
        }
        if (prefix >= 32) {
            return false;
        }
        int fullBytes = prefix / 8;
        int remainingBits = prefix % 8;
        for (int i = fullBytes; i < 4; i++) {
            int mask;
            if (i == fullBytes && remainingBits > 0) {
                mask = 0xff >>> remainingBits;
            } else {
                mask = 0xff;
            }
            if ((bytes[i] & mask) != 0) {
                return false;
            }
        }
        return true;
    }

    static boolean isIpv6NetworkAddress(byte[] bytes, int prefix) {
        if (prefix < 0 || prefix > 128 || prefix >= 128) {
            return false;
        }
        int fullBytes = prefix / 8;
        int remainingBits = prefix % 8;
        for (int i = fullBytes; i < 16; i++) {
            int mask;
            if (i == fullBytes && remainingBits > 0) {
                mask = 0xff >>> remainingBits;
            } else {
                mask = 0xff;
            }
            if ((bytes[i] & mask) != 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Canonicalizes aa:bb:cc:dd:ee:ff, aa-bb-..., aabb.ccdd.eeff to 12 lowercase
     * hex digits, or returns null.
     */
    static String canonicalMac(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ':' || c == '-' || c == '.') {
                continue;
            }
            int digit = Character.digit(c, 16);
            if (digit < 0) {
                return null;
            }
            digits.append(Character.toLowerCase(c));
        }
        if (digits.length() != 12) {
            return null;
        }
        // Validate separators/formats strictly (common formats only).
        String lower = text.toLowerCase(Locale.ROOT);
        boolean colon = lower.matches("[0-9a-f]{2}(?::[0-9a-f]{2}){5}");
        boolean dash = lower.matches("[0-9a-f]{2}(?:-[0-9a-f]{2}){5}");
        boolean dotted = lower.matches("[0-9a-f]{4}(?:\\.[0-9a-f]{4}){2}");
        if (!colon && !dash && !dotted) {
            return null;
        }
        return digits.toString();
    }

    static String formatMacColon(String canonical) {
        if (canonical == null || canonical.length() != 12) {
            return null;
        }
        return canonical.substring(0, 2) + ":" + canonical.substring(2, 4) + ":"
                + canonical.substring(4, 6) + ":" + canonical.substring(6, 8) + ":"
                + canonical.substring(8, 10) + ":" + canonical.substring(10, 12);
    }
}
