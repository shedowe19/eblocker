package org.eblocker.server.http.ssl;

import com.google.common.net.InetAddresses;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.net.IDN;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Strict host/IP validation for HTTPS exceptions. Hostnames follow the
 * CentralDomainRuleService normalization semantics but reject schemes, paths,
 * wildcards, bare TLDs and IP literals unless explicitly allowed (exact
 * exceptions only). IP literals are normalized and returned as kind IP.
 */
public final class SslExceptionHostValidator {
    public static final String KIND_HOST = "HOST";
    public static final String KIND_IP = "IP";

    private static final Pattern LABEL_PATTERN = Pattern.compile("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$");
    private static final Pattern SCHEME_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*://.*");

    private SslExceptionHostValidator() {
    }

    public record NormalizedHost(String host, String kind) {
    }

    public static NormalizedHost normalize(String input, boolean allowIp) {
        if (input == null || input.trim().isEmpty()) {
            throw new BadRequestException("HOST_REQUIRED");
        }
        String value = input.trim();
        if (value.chars().anyMatch(Character::isWhitespace) || SCHEME_PATTERN.matcher(value).matches()) {
            throw new BadRequestException("INVALID_HOST");
        }
        if (value.indexOf('/') >= 0 || value.indexOf('?') >= 0 || value.indexOf('#') >= 0
                || value.indexOf('@') >= 0 || value.indexOf('*') >= 0 || value.indexOf('[') >= 0
                || value.indexOf(']') >= 0 || value.indexOf('%') >= 0) {
            throw new BadRequestException("INVALID_HOST");
        }
        if (InetAddresses.isInetAddress(value)) {
            if (!allowIp) {
                throw new BadRequestException("IP_EXACT_ONLY");
            }
            return new NormalizedHost(InetAddresses.toAddrString(InetAddresses.forString(value)), KIND_IP);
        }
        if (value.indexOf(':') >= 0 || value.startsWith(".") || value.endsWith(".") || value.contains("..")) {
            throw new BadRequestException("INVALID_HOST");
        }
        String ascii;
        try {
            ascii = IDN.toASCII(value, IDN.ALLOW_UNASSIGNED);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("INVALID_HOST");
        }
        String normalized = ascii.toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || normalized.length() > 253) {
            throw new BadRequestException("INVALID_HOST");
        }
        String[] labels = normalized.split("\\.", -1);
        if (labels.length < 2) {
            throw new BadRequestException("INVALID_HOST");
        }
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63 || !LABEL_PATTERN.matcher(label).matches()) {
                throw new BadRequestException("INVALID_HOST");
            }
        }
        String tld = labels[labels.length - 1];
        if (!tld.chars().anyMatch(Character::isLetter)) {
            throw new BadRequestException("INVALID_HOST");
        }
        if (normalized.length() > 253) {
            throw new BadRequestException("INVALID_HOST");
        }
        return new NormalizedHost(normalized, KIND_HOST);
    }

    public static boolean isIpLiteral(String host) {
        return host != null && InetAddresses.isInetAddress(host.trim());
    }

    public static String exactHostRegex(String host) {
        StringBuilder sb = new StringBuilder("^");
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if ("\\.^$|?*+()[]{}".indexOf(c) >= 0) {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.append('$').toString();
    }
}
