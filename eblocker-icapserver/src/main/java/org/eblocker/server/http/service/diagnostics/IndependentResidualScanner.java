package org.eblocker.server.http.service.diagnostics;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Independent post-redaction scanner used by the verifier. It deliberately
 * does not reuse the redaction pass patterns/boundaries: known discovered
 * values are searched as raw substrings outside emitted pseudonym tokens
 * (case-insensitive), and PII classes use separately written detectors.
 * Findings are category labels only; raw values are never returned or logged.
 */
final class IndependentResidualScanner {
    private static final Set<String> ALLOWED_PUBLIC_HOSTS = new HashSet<>(Arrays.asList(
            "my.eblocker.org", "eblocker.org", "www.eblocker.org"));

    // Non-TLD file/systemd/section-id suffixes only. Real TLDs and hostname
    // suffixes such as .network, .localdomain, .zip, .md, .sh, .py, .so, .sa
    // are intentionally not excluded here.
    private static final Set<String> NON_HOST_SUFFIXES = new HashSet<>(Arrays.asList(
            "log", "txt", "json", "tsv", "csv", "xml", "html", "htm", "conf", "cfg", "ini",
            "properties", "service", "socket", "timer", "target", "mount", "slice", "scope", "path",
            "automount", "swap", "device", "pem", "key", "crt", "cert", "der", "p12", "gz", "xz",
            "jar", "list", "rules", "pid", "lock", "state", "cache", "db", "sqlite", "bin", "class",
            "java", "yaml", "yml", "js", "css", "vue", "map", "dat", "history", "term", "old", "bak",
            "tmp", "swp", "ovpn", "lease", "leases", "instance", "settings", "stats", "ipv4", "ipv6",
            "system", "journal", "last", "certvalidator", "apt", "updates", "install", "recover",
            "dns", "firewall", "tasks", "logs", "openvpn", "d", "h", "c", "o", "a"));

    private static final Set<String> PSEUDO_LOGINS = new HashSet<>(Arrays.asList(
            "reboot", "shutdown", "wtmp", "runlevel"));

    private static final Set<String> SSID_STOPWORDS = new HashSet<>(Arrays.asList(
            "is", "are", "was", "were", "of", "for", "the", "a", "an", "to", "in", "on", "not", "no",
            "enabled", "disabled", "hidden", "mode", "name", "list", "and", "or", "set", "none",
            "unknown", "null", "true", "false"));

    private static final Pattern URL_DETECTOR = Pattern.compile(
            "(?i)\\b[a-z][a-z0-9+.-]{1,15}://\\S+");
    private static final Pattern EMAIL_DETECTOR = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");
    private static final Pattern IPV4_DETECTOR = Pattern.compile(
            "(?<![0-9])\\d{1,3}(?:\\.\\d{1,3}){3}(?![0-9])");
    private static final Pattern MAC_DETECTOR = Pattern.compile(
            "(?i)(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}|[0-9a-f]{4}\\.[0-9a-f]{4}\\.[0-9a-f]{4}");
    private static final Pattern IPV6_DETECTOR = Pattern.compile(
            "\\[[0-9A-Fa-f:.%]+\\]|[0-9A-Fa-f:.%]{2,}");
    // RFC3339/ISO-8601 timestamps (fractional seconds and numeric offsets are
    // legitimate generated data, e.g. manifest generatedAt). Masked before
    // FQDN scanning so fragments like "46.123Z" are never misread as hosts.
    private static final Pattern TIMESTAMP_SPAN = Pattern.compile(
            "(?<!\\d)\\d{4}-\\d{2}-\\d{2}[Tt ]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?"
                    + "(?:[Zz]|[+-]\\d{2}:?\\d{2})?(?!\\d)"
                    + "|(?<![\\d:])\\d{1,2}:\\d{2}:\\d{2}(?:[.,]\\d+)?"
                    + "(?:[Zz]|[+-]\\d{2}:?\\d{2})?(?!\\d)");
    // Last label allows letters/digits/hyphens (e.g. "example2"), but pure
    // numeric labels and numeric+Z fragments ("123", "123Z") are rejected in
    // hasFqdn; timestamps are additionally masked before scanning.
    private static final Pattern FQDN_DETECTOR = Pattern.compile(
            "(?<![A-Za-z0-9_-])(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+"
                    + "[A-Za-z0-9][A-Za-z0-9-]{1,23}(?![A-Za-z0-9_-])");
    private static final Pattern SSID_DETECTOR = Pattern.compile(
            "(?i)\\b(?:ssid|wpa_ssid|wireless_ssid)\\b(?:\\s*[:=]\\s*|\\s+)"
                    + "(?:'([^']*)'|\"([^\"]*)\"|([^\\s,;'\"()\\[\\]{}]+))");
    private static final Pattern KEYED_DETECTOR = Pattern.compile(
            "(?i)\\b(deviceRegisteredBy|registeredBy|registered_by|deviceId|device_id|registrationId|"
                    + "registrationIdentifier|deviceName|device_name|registrationCpuSerial|cpuSerial|"
                    + "serialNumber|deviceSerial|serial|hostname|hostName|dnsName|commonName|CN|"
                    + "username|userName)\\b[\"']?\\s*[:=]\\s*"
                    + "(?:\"([^\"]*)\"|'([^']*)'|([^\\s,;}\\]\"']+))");
    private static final Pattern OPENVPN_PATH_DETECTOR = Pattern.compile(
            "/etc/openvpn/([A-Za-z0-9_][A-Za-z0-9_.-]*)");
    private static final Pattern HOME_DETECTOR = Pattern.compile("/home/([A-Za-z0-9._-]+)");
    private static final Pattern FOR_USER_DETECTOR = Pattern.compile(
            "(?i)\\b(?:for user|session opened for user|session closed for user)\\s+([^\\s,;]+)");
    private static final Pattern USER_ASSIGN_DETECTOR = Pattern.compile(
            "(?i)\\b(?:USER|UID|username)\\s*=\\s*([^\\s,;&\"'}]+)");
    private static final Pattern TOKEN_SPAN = Pattern.compile(
            "\\[[a-z0-9-]+\\]|(?:net-\\d+(?:-host-\\d+)?|[a-z]+-\\d+(?:-[a-z]+-\\d+)?)(?:/\\d+)?",
            Pattern.CASE_INSENSITIVE);

    private IndependentResidualScanner() {
    }

    static Set<String> scan(String text, String entryName, RedactionContext context, boolean checkKnownValues) {
        Set<String> findings = new LinkedHashSet<>();
        if (text == null || text.isEmpty()) {
            return findings;
        }
        if (URL_DETECTOR.matcher(text).find()) {
            findings.add("url");
        }
        if (hasIpv4(text)) {
            findings.add("ipv4");
        }
        if (hasIpv6(text)) {
            findings.add("ipv6");
        }
        if (hasMac(text)) {
            findings.add("mac");
        }
        if (EMAIL_DETECTOR.matcher(text).find()) {
            findings.add("email");
        }
        if (hasSsid(text)) {
            findings.add("ssid");
        }
        if (hasKeyedValue(text)) {
            findings.add("identifier");
        }
        if (hasFqdn(text)) {
            findings.add("host");
        }
        if (hasUsername(text, entryName)) {
            findings.add("user");
        }
        if (hasOpenvpnPath(text)) {
            findings.add("file");
        }
        if (checkKnownValues && hasKnownValue(text, context)) {
            findings.add("known_value");
        }
        return findings;
    }

    static Set<String> scanGenerated(String text) {
        Set<String> findings = new LinkedHashSet<>();
        if (text == null || text.isEmpty()) {
            return findings;
        }
        if (URL_DETECTOR.matcher(text).find()) {
            findings.add("url");
        }
        if (hasIpv4(text)) {
            findings.add("ipv4");
        }
        if (hasIpv6(text)) {
            findings.add("ipv6");
        }
        if (hasMac(text)) {
            findings.add("mac");
        }
        if (EMAIL_DETECTOR.matcher(text).find()) {
            findings.add("email");
        }
        if (hasFqdn(text)) {
            findings.add("host");
        }
        return findings;
    }

    private static boolean hasIpv4(String text) {
        Matcher matcher = IPV4_DETECTOR.matcher(text);
        while (matcher.find()) {
            byte[] parsed = IpAddressUtil.parseIpv4(matcher.group());
            if (parsed != null && !IpAddressUtil.isIpv4Literal(IpAddressUtil.canonicalIpv4(parsed))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasIpv6(String text) {
        Matcher matcher = IPV6_DETECTOR.matcher(text);
        while (matcher.find()) {
            String raw = matcher.group();
            if (raw.startsWith("[")) {
                raw = raw.substring(1, raw.length() - 1);
            }
            int zone = raw.indexOf('%');
            if (zone >= 0) {
                raw = raw.substring(0, zone);
            }
            int slash = raw.indexOf('/');
            if (slash >= 0) {
                raw = raw.substring(0, slash);
            }
            while (!raw.isEmpty() && (raw.endsWith(".") || raw.endsWith(":"))) {
                if (raw.endsWith("::")) {
                    break;
                }
                raw = raw.substring(0, raw.length() - 1);
            }
            if (raw.indexOf(':') < 0) {
                continue;
            }
            byte[] parsed = IpAddressUtil.parseIpv6(raw);
            if (parsed != null && !IpAddressUtil.isIpv6Literal(IpAddressUtil.canonicalIpv6(parsed))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasMac(String text) {
        Matcher matcher = MAC_DETECTOR.matcher(text);
        while (matcher.find()) {
            if (IpAddressUtil.canonicalMac(matcher.group()) != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasFqdn(String text) {
        String withoutTimestamps = TIMESTAMP_SPAN.matcher(text).replaceAll(" ");
        Matcher matcher = FQDN_DETECTOR.matcher(withoutTimestamps);
        while (matcher.find()) {
            String raw = matcher.group();
            String lower = raw.toLowerCase(Locale.ROOT);
            while (lower.endsWith(".")) {
                lower = lower.substring(0, lower.length() - 1);
            }
            if (lower.isEmpty() || ALLOWED_PUBLIC_HOSTS.contains(lower)) {
                continue;
            }
            if (lower.matches("\\d+(?:\\.\\d+)+")) {
                continue;
            }
            int dot = lower.lastIndexOf('.');
            if (dot < 0) {
                continue;
            }
            String lastLabel = lower.substring(dot + 1);
            if (NON_HOST_SUFFIXES.contains(lastLabel)
                    || !lastLabel.matches(".*[a-z].*")
                    || lastLabel.matches("\\d+")
                    || lastLabel.matches("\\d+[z]")) {
                continue;
            }
            return true;
        }
        return false;
    }

    private static boolean hasSsid(String text) {
        Matcher matcher = SSID_DETECTOR.matcher(text);
        while (matcher.find()) {
            String value = matcher.group(1) != null ? matcher.group(1)
                    : (matcher.group(2) != null ? matcher.group(2) : matcher.group(3));
            if (value == null || value.isEmpty()) {
                continue;
            }
            if (matcher.group(3) != null) {
                int end = value.length();
                while (end > 0 && ".,:;!?".indexOf(value.charAt(end - 1)) >= 0) {
                    end--;
                }
                value = value.substring(0, end);
            }
            if (value.isEmpty() || FreeTextRedactor.isTokenValue(value)
                    || SSID_STOPWORDS.contains(value.toLowerCase(Locale.ROOT))) {
                continue;
            }
            return true;
        }
        return false;
    }

    private static boolean hasKeyedValue(String text) {
        Matcher matcher = KEYED_DETECTOR.matcher(text);
        while (matcher.find()) {
            String value = matcher.group(2) != null ? matcher.group(2)
                    : (matcher.group(3) != null ? matcher.group(3) : matcher.group(4));
            if (value == null || value.isEmpty()) {
                continue;
            }
            String trimmed = value.trim();
            if (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed)
                    || FreeTextRedactor.isTokenValue(trimmed)) {
                continue;
            }
            String key = matcher.group(1).toLowerCase(Locale.ROOT);
            if (("user".equals(key) || "username".equals(key) || "registeredby".equals(key)
                    || "deviceregisteredby".equals(key))
                    && PSEUDO_LOGINS.contains(trimmed.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (("cn".equals(key) || "commonname".equals(key)) && trimmed.matches("(?i)sha(?:1|256|384|512)?with.*")) {
                continue;
            }
            return true;
        }
        return false;
    }

    private static boolean hasUsername(String text, String entryName) {
        Matcher home = HOME_DETECTOR.matcher(text);
        while (home.find()) {
            String value = home.group(1);
            if (!FreeTextRedactor.isTokenValue(value) && !PSEUDO_LOGINS.contains(value.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        Matcher forUser = FOR_USER_DETECTOR.matcher(text);
        while (forUser.find()) {
            String value = forUser.group(1);
            if (!FreeTextRedactor.isTokenValue(value) && !PSEUDO_LOGINS.contains(value.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        Matcher assign = USER_ASSIGN_DETECTOR.matcher(text);
        while (assign.find()) {
            String value = assign.group(1);
            if (!FreeTextRedactor.isTokenValue(value) && !PSEUDO_LOGINS.contains(value.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        if (entryName != null && entryName.endsWith("last.txt")) {
            for (String line : text.split("\n", -1)) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                String first = line.trim().split("\\s+", 2)[0];
                if (!FreeTextRedactor.isTokenValue(first)
                        && !PSEUDO_LOGINS.contains(first.toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasOpenvpnPath(String text) {
        Matcher matcher = OPENVPN_PATH_DETECTOR.matcher(text);
        while (matcher.find()) {
            String value = matcher.group(1);
            if (!".".equals(value) && !"..".equals(value) && !FreeTextRedactor.isTokenValue(value)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasKnownValue(String text, RedactionContext context) {
        String textLower = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        List<int[]> emittedSpans = findEmittedTokenSpans(text);
        for (RedactionContext.KnownValue known : context.verifiableKnownValues()) {
            String raw = known.getRaw();
            if (raw == null || raw.isEmpty()) {
                continue;
            }
            boolean strictValue = context.hasStrictTokenBoundary(known.getCanonical());
            if (!strictValue && context.isEmittedToken(raw)) {
                continue;
            }
            String rawLower = Normalizer.normalize(raw, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
            if (rawLower.isEmpty()) {
                continue;
            }
            if (rawLower.length() == 1) {
                Pattern single = Pattern.compile("(?i)(?<![a-z0-9])" + Pattern.quote(rawLower) + "(?![a-z0-9])");
                Matcher matcher = single.matcher(text);
                while (matcher.find()) {
                    if (!insideAnySpan(emittedSpans, matcher.start(), matcher.end())) {
                        return true;
                    }
                }
                continue;
            }
            if (strictValue) {
                // OS hostname: token boundary matching avoids false failures on
                // unrelated words containing the hostname as a substring. Do not
                // skip matches inside emitted-token spans: a raw hostname equal to
                // a generated token must never be hidden by the token skip.
                Pattern strict = Pattern.compile(
                        "(?<![A-Za-z0-9_-])" + Pattern.quote(raw) + "(?![A-Za-z0-9_-])",
                        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
                if (strict.matcher(text).find()) {
                    return true;
                }
                continue;
            }
            int from = 0;
            while (from <= textLower.length() - rawLower.length()) {
                int index = textLower.indexOf(rawLower, from);
                if (index < 0) {
                    break;
                }
                if (!insideAnySpan(emittedSpans, index, index + rawLower.length())) {
                    return true;
                }
                from = index + 1;
            }
        }
        return false;
    }

    private static List<int[]> findEmittedTokenSpans(String text) {
        List<int[]> spans = new ArrayList<>();
        Matcher matcher = TOKEN_SPAN.matcher(text);
        while (matcher.find()) {
            if (isKnownEmittedToken(matcher.group())) {
                spans.add(new int[]{matcher.start(), matcher.end()});
            }
        }
        return spans;
    }

    private static boolean isKnownEmittedToken(String candidate) {
        if (candidate == null) {
            return false;
        }
        String value = candidate;
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        if ("excluded-secret".equalsIgnoreCase(value)) {
            return true;
        }
        int slash = value.indexOf('/');
        if (slash > 0) {
            value = value.substring(0, slash);
        }
        return value.matches("(?:net-\\d+(?:-host-\\d+)?|[a-z]+-\\d+(?:-[a-z]+-\\d+)?)");
    }

    private static boolean insideAnySpan(List<int[]> spans, int start, int end) {
        for (int[] span : spans) {
            if (start >= span[0] && end <= span[1]) {
                return true;
            }
        }
        return false;
    }
}
