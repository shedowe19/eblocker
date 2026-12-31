package org.eblocker.server.http.service.diagnostics;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Resolves the local OS hostname (e.g. the syslog/journal prefix hostname)
 * from the system hostname file. Invalid, empty, IP-literal or localhost-like
 * values are ignored safely and never registered as redaction identities.
 */
public final class SystemHostname {
    public static final String DEFAULT_PATH = "/etc/hostname";

    private static final Set<String> IGNORED = new HashSet<>(Arrays.asList(
            "localhost", "localhost.localdomain", "localdomain", "local",
            "ip6-localhost", "ip6-loopback", "unknown", "none", "default"));

    private static final java.util.regex.Pattern VALID = java.util.regex.Pattern.compile(
            "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"
                    + "(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*");

    private SystemHostname() {
    }

    public static String readDefault() {
        return read(Paths.get(DEFAULT_PATH));
    }

    /**
     * Reads the first non-blank line of the given hostname file and returns a
     * validated candidate, or null when absent/unreadable/invalid.
     */
    public static String read(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return null;
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    return normalizeCandidate(line);
                }
            }
            return null;
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    /**
     * Normalizes and validates a hostname candidate. Returns null for empty,
     * too short/long, invalid-syntax, IP-literal or localhost-like values.
     */
    public static String normalizeCandidate(String raw) {
        if (raw == null) {
            return null;
        }
        String value = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (value.startsWith("\uFEFF")) {
            value = value.substring(1).trim();
        }
        while (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        if (value.length() < 2 || value.length() > 253) {
            return null;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (IGNORED.contains(lower)) {
            return null;
        }
        if (IpAddressUtil.parseIpv4(value) != null || IpAddressUtil.parseIpv6(value) != null) {
            return null;
        }
        if (!VALID.matcher(value).matches()) {
            return null;
        }
        return value;
    }
}
