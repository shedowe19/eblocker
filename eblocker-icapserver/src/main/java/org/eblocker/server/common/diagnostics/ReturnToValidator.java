package org.eblocker.server.common.diagnostics;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Validates relative returnTo/origin URLs. Absolute URLs, scheme URLs,
 * protocol-relative URLs, backslashes, control characters and ".." path
 * traversal are rejected.
 */
public final class ReturnToValidator {

    private static final int MAX_LENGTH = 2048;
    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:");

    private ReturnToValidator() {
    }

    public static void validate(String value) {
        if (!isValid(value)) {
            throw new org.eblocker.server.http.web.exception.BadRequestException(
                    "adminconsole.diagnostics.error.invalidOrigin");
        }
    }

    public static boolean isValid(String value) {
        if (value == null || value.isEmpty() || value.length() > MAX_LENGTH) {
            return false;
        }
        if (!hasOnlySafeRawChars(value)) {
            return false;
        }
        if (value.contains("\\") || value.startsWith("//")) {
            return false;
        }
        if (SCHEME.matcher(value).find()) {
            return false;
        }
        if (!(value.startsWith("/") || value.startsWith("#") || value.startsWith("?"))) {
            return false;
        }
        String decoded = value;
        for (int i = 0; i < 3; i++) {
            String next;
            try {
                next = URLDecoder.decode(decoded.replace("+", "%2B"), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                return false;
            }
            if (next.equals(decoded)) {
                break;
            }
            decoded = next;
        }
        if (!hasOnlySafeDecodedChars(decoded)) {
            return false;
        }
        if (decoded.contains("\\") || decoded.startsWith("//") || SCHEME.matcher(decoded).find()) {
            return false;
        }
        if (decoded.contains("..")) {
            return false;
        }
        return !decoded.toLowerCase(Locale.ROOT).contains("%2e%2e");
    }

    private static boolean hasOnlySafeRawChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c == 0x7f) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasOnlySafeDecodedChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return false;
            }
        }
        return true;
    }
}
