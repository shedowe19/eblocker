package org.eblocker.server.http.service.diagnostics;

import java.nio.charset.StandardCharsets;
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
 * Ordered free-text redaction passes for SUPPORT. Every replacement is
 * recorded in the report's RedactionContext so tokens stay consistent across
 * all archive entries. The passes are heuristic; RedactionVerifier re-scans
 * the output fail-closed.
 */
final class FreeTextRedactor {
    static final Pattern TOKEN_VALUE = Pattern.compile(
            "^(?:\\[[a-z0-9-]+\\]|(?:[a-z][a-z0-9]*-\\d+)(?:-[a-z]+-\\d+)?(?:/\\d+)?)$",
            Pattern.CASE_INSENSITIVE);

    private static final Set<String> ALLOWED_HOSTS = new HashSet<>(Arrays.asList(
            "my.eblocker.org", "eblocker.org", "www.eblocker.org"));

    // Common file/systemd suffixes that make a dotted token a file or unit
    // name rather than a DNS name.
    private static final Set<String> EXCLUDED_EXTENSIONS = new HashSet<>(Arrays.asList(
            "log", "txt", "json", "tsv", "csv", "xml", "html", "htm", "conf", "cfg", "ini",
            "properties", "service", "socket", "timer", "target", "mount", "slice", "scope", "path",
            "automount", "swap", "device", "pem", "key", "crt", "cert", "der", "p12", "gz", "xz",
            "jar", "list", "rules", "pid", "lock", "state", "cache", "db", "sqlite",
            "bin", "class", "java", "yaml", "yml", "js", "css", "vue", "map", "dat",
            "history", "term", "old", "bak", "tmp", "swp", "ovpn", "lease", "leases",
            "instance", "settings", "stats", "ipv4", "ipv6", "system", "journal", "last",
            "certvalidator", "apt", "updates", "install", "recover", "dns", "firewall", "tasks",
            "logs", "openvpn", "d", "h", "c", "o", "a"));

    private static final Pattern URL = Pattern.compile(
            "\\b[A-Za-z][A-Za-z0-9+.-]{1,15}://[^\\s\"'<>\\\\]+");

    private static final Pattern IPV6_BRACKETED = Pattern.compile(
            "\\[([0-9A-Fa-f:.]+(?:%[A-Za-z0-9_.-]+)?)\\](?::(\\d{1,5}))?(?:/(\\d{1,3}))?");

    private static final Pattern IPV6_CANDIDATE = Pattern.compile(
            "(?<![0-9A-Za-z_.:-])"
                    + "(?=[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*:)"
                    + "([0-9A-Fa-f:.]+(?:%[A-Za-z0-9_.-]+)?)"
                    + "(?:/(\\d{1,3}))?"
                    + "(?![0-9A-Za-z_:-])");

    private static final Pattern IPV4 = Pattern.compile(
            "(?<![0-9.])((?:\\d{1,3}\\.){3}\\d{1,3})(?:/(\\d{1,3}))?(?![0-9])(?!\\.[0-9])");

    private static final Pattern MAC_COLON_DASH = Pattern.compile(
            "(?<![0-9A-Fa-f])([0-9A-Fa-f]{2}(?:[:-][0-9A-Fa-f]{2}){5})(?![0-9A-Fa-f])");

    private static final Pattern MAC_DOTTED = Pattern.compile(
            "(?<![0-9A-Fa-f])([0-9A-Fa-f]{4}\\.[0-9A-Fa-f]{4}\\.[0-9A-Fa-f]{4})(?![0-9A-Fa-f])");

    private static final Pattern BSSID_CONTEXT = Pattern.compile("(?i)\\bbssid\\b");

    private static final Pattern EMAIL = Pattern.compile(
            "(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");

    private static final Pattern SSID = Pattern.compile(
            "(?i)(\\b(?:ssid|wpa_ssid|wireless_ssid)\\b\\s*[:=]\\s*)"
                    + "(?:'([^']*)'|\"([^\"]*)\"|([^\\s,;]+))");

    private static final Pattern SSID_QUOTED = Pattern.compile(
            "(?i)(\\b(?:ssid|wpa_ssid|wireless_ssid)\\b\\s+)('([^']*)'|\"([^\"]*)\")");

    // Unquoted "SSID <name>" (driver/wpa_cli/hostapd style).
    private static final Pattern SSID_BARE = Pattern.compile(
            "(?i)(\\b(?:ssid|wpa_ssid|wireless_ssid)\\b\\s+)(?![:=])([^\\s,;'\"()\\[\\]{}]+)");

    private static final Set<String> SSID_STOPWORDS = new HashSet<>(Arrays.asList(
            "is", "are", "was", "were", "of", "for", "the", "a", "an", "to", "in", "on", "not", "no",
            "enabled", "disabled", "hidden", "mode", "name", "list", "and", "or", "set", "none",
            "unknown", "null", "true", "false"));

    // Last label allows letters/digits/hyphens (e.g. "example2"); pure
    // numeric labels and numeric+Z timestamp fragments ("123", "123Z") are
    // rejected in isFqdnCandidate, as are all-numeric versions ("4.6.14") and
    // mixed-case labels (camelCase/PascalCase JVM property or class names).
    // A leading hyphen or underscore is allowed as a delimiter so
    // "-host.example.com" / "_host.example.com" still match; "-D..." JVM
    // property names are excluded by context below.
    static final Pattern FQDN = Pattern.compile(
            "(?<![A-Za-z0-9.])(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+"
                    + "[A-Za-z0-9][A-Za-z0-9-]{1,62}(?![A-Za-z0-9_-]|\\.[A-Za-z0-9])");

    private static final Pattern FOR_USER = Pattern.compile("(?i)(\\bfor user\\s+)([A-Za-z0-9._-]+)");
    private static final Pattern USER_KEY = Pattern.compile(
            "(?i)(\\b(?:USER|UID|username)\\s*=\\s*)([^\\s,;&\"'}]+)");
    private static final Pattern HOME_PATH = Pattern.compile("(/home/)([A-Za-z0-9._-]+)");
    private static final Pattern SESSION_USER = Pattern.compile(
            "(?i)(session (?:opened|closed) for user\\s+)(\\S+)");

    private static final Pattern OPENVPN_PATH = Pattern.compile(
            "(/etc/openvpn/)([A-Za-z0-9_][A-Za-z0-9_.-]*)");

    private static final Pattern CLIENT_HOSTNAME = Pattern.compile(
            "(?i)(client-hostname\\s+\")([^\"]*)(\")");
    private static final Pattern DHCP_UID = Pattern.compile("(?i)(\\buid\\s+\")([^\"]*)(\")");

    private static final class KeyedRule {
        private final Pattern pattern;
        private final RedactionContext.Category category;
        private final boolean hostTyped;
        private final boolean username;

        private KeyedRule(String keys, RedactionContext.Category category, boolean hostTyped, boolean username) {
            this.pattern = Pattern.compile("(?i)(\\b(?:" + keys + ")\\b[\"']?\\s*[:=]\\s*)"
                    + "(?:\"([^\"]*)\"|'([^']*)'|([^\\s,;}\\]\"']+))");
            this.category = category;
            this.hostTyped = hostTyped;
            this.username = username;
        }
    }

    private static final List<KeyedRule> KEYED_RULES = Arrays.asList(
            new KeyedRule("deviceRegisteredBy|registeredBy|registered_by", RedactionContext.Category.USER, false, true),
            new KeyedRule("username|userName", RedactionContext.Category.USER, false, true),
            new KeyedRule("deviceId|device_id|registrationId|registration_id|registrationIdentifier",
                    RedactionContext.Category.DEVID, false, false),
            new KeyedRule("registrationCpuSerial|cpuSerial|serialNumber|serial_number|deviceSerial|serial",
                    RedactionContext.Category.SERIAL, false, false),
            new KeyedRule("deviceName|device_name", RedactionContext.Category.DEVICE, false, false),
            new KeyedRule("hostname|hostName|host_name|dnsName|dns_name|commonName|CN", RedactionContext.Category.HOST, true, false));

    private final RedactionContext context;

    FreeTextRedactor(RedactionContext context) {
        this.context = context;
    }

    private static final class DecodedText {
        private final String text;
        private final java.nio.charset.Charset charset;

        private DecodedText(String text, java.nio.charset.Charset charset) {
            this.text = text;
            this.charset = charset;
        }
    }

    static String decode(byte[] content) {
        return decodeText(content).text;
    }

    private static DecodedText decodeText(byte[] content) {
        if (content == null) {
            return new DecodedText("", StandardCharsets.UTF_8);
        }
        try {
            java.nio.charset.CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            String text = decoder.decode(java.nio.ByteBuffer.wrap(content)).toString();
            return new DecodedText(Normalizer.normalize(text, Normalizer.Form.NFC), StandardCharsets.UTF_8);
        } catch (java.nio.charset.CharacterCodingException e) {
            return new DecodedText(new String(content, StandardCharsets.ISO_8859_1), StandardCharsets.ISO_8859_1);
        }
    }

    static byte[] encode(String text, byte[] original) {
        // Use UTF-8 when the input was valid UTF-8, otherwise ISO-8859-1 byte transparency.
        try {
            java.nio.charset.CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            decoder.decode(java.nio.ByteBuffer.wrap(original == null ? new byte[0] : original));
            return text.getBytes(StandardCharsets.UTF_8);
        } catch (java.nio.charset.CharacterCodingException e) {
            return text.getBytes(StandardCharsets.ISO_8859_1);
        }
    }

    String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = redactUrls(text);
        result = redactKeyedValues(result);
        result = redactDhcpTokens(result);
        result = redactIpv6(result);
        result = redactIpv4(result);
        result = redactMacs(result);
        result = redactEmails(result);
        result = redactSsids(result);
        result = redactFqdns(result);
        result = redactUsernames(result);
        result = redactOpenvpnPaths(result);
        result = redactKnownValues(result);
        return result;
    }

    String redactStatus(String text) {
        return redact(text);
    }

    String redactLast(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder builder = new StringBuilder();
        int start = 0;
        while (start <= normalized.length()) {
            int end = normalized.indexOf('\n', start);
            String line = end < 0 ? normalized.substring(start) : normalized.substring(start, end);
            builder.append(redactLastLine(line));
            if (end < 0) {
                break;
            }
            builder.append('\n');
            start = end + 1;
            if (start == normalized.length()) {
                break;
            }
        }
        return builder.toString();
    }

    private String redactLastLine(String line) {
        if (line.trim().isEmpty()) {
            return line;
        }
        Matcher matcher = Pattern.compile("^(\\S+)(\\s+)(\\S+)(\\s+)(\\S+)(.*)$").matcher(line);
        if (!matcher.matches()) {
            return redact(line);
        }
        String user = matcher.group(1);
        String separator1 = matcher.group(2);
        String tty = matcher.group(3);
        String separator2 = matcher.group(4);
        String source = matcher.group(5);
        String rest = matcher.group(6);
        String userOut = user;
        if (!RedactionContext.isAllowedUsername(user)) {
            String token = context.tokenFor(RedactionContext.Category.USER, user);
            context.count(RedactionContext.Category.USER, 1);
            userOut = token;
        }
        String sourceOut = source;
        if (!RedactionContext.isAllowedUsername(user) && isHostLikeLastSource(source)) {
            String token = context.tokenFor(RedactionContext.Category.HOST, source);
            context.count(RedactionContext.Category.HOST, 1);
            sourceOut = token;
        }
        String assembled = userOut + separator1 + tty + separator2 + sourceOut + rest;
        return redact(assembled);
    }

    private static boolean isHostLikeLastSource(String source) {
        if (source == null || source.isEmpty() || source.startsWith(":") || source.startsWith("-")) {
            return false;
        }
        if (IpAddressUtil.parseIpv4(source) != null || IpAddressUtil.parseIpv6(source) != null) {
            return false;
        }
        if (source.matches("(?i)(mon|tue|wed|thu|fri|sat|sun|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|am|pm)")) {
            return false;
        }
        return source.matches("[A-Za-z0-9._-]+") && (source.contains(".") || source.contains("-"));
    }

    String redactDhcpLeases(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return redact(redactDhcpTokens(text));
    }

    private String redactDhcpTokens(String text) {
        String result = replaceGrouped(CLIENT_HOSTNAME, text, (matcher) -> {
            String value = matcher.group(2);
            if (value == null || value.isEmpty() || isTokenValue(value)) {
                return matcher.group(0);
            }
            String token = context.tokenFor(RedactionContext.Category.HOST, value);
            context.count(RedactionContext.Category.HOST, 1);
            return matcher.group(1) + token + matcher.group(3);
        });
        return replaceGrouped(DHCP_UID, result, (matcher) -> {
            String value = matcher.group(2);
            if (value == null || value.isEmpty() || isTokenValue(value)) {
                return matcher.group(0);
            }
            String token = context.tokenFor(RedactionContext.Category.DEVID, value);
            context.count(RedactionContext.Category.DEVID, 1);
            return matcher.group(1) + token + matcher.group(3);
        });
    }

    private static final class IpCandidate {
        private final String value;
        private final String trailing;

        private IpCandidate(String value, String trailing) {
            this.value = value;
            this.trailing = trailing;
        }
    }

    private static IpCandidate trimIpv6Candidate(String raw) {
        String value = raw;
        StringBuilder trailing = new StringBuilder();
        while (!value.isEmpty() && value.endsWith(".")) {
            trailing.insert(0, '.');
            value = value.substring(0, value.length() - 1);
        }
        while (value.endsWith(":") && !value.endsWith("::")) {
            trailing.insert(0, ':');
            value = value.substring(0, value.length() - 1);
        }
        return new IpCandidate(value, trailing.toString());
    }

    private String redactUrls(String text) {
        Matcher matcher = URL.matcher(text);
        StringBuilder builder = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String raw = matcher.group();
            int end = raw.length();
            while (end > 0 && ".,;:!?)]}".indexOf(raw.charAt(end - 1)) >= 0) {
                end--;
            }
            String core = raw.substring(0, end);
            String trailing = raw.substring(end);
            if (core.isEmpty()) {
                continue;
            }
            String token = context.urlToken(core);
            context.count(RedactionContext.Category.URL, 1);
            builder.append(text, last, matcher.start()).append(token).append(trailing);
            last = matcher.end();
        }
        builder.append(text, last, text.length());
        return builder.toString();
    }

    private String redactKeyedValues(String text) {
        String result = text;
        for (KeyedRule rule : KEYED_RULES) {
            result = replaceGrouped(rule.pattern, result, (matcher) -> {
                int valueGroup = matcher.group(2) != null ? 2 : (matcher.group(3) != null ? 3 : 4);
                String value = matcher.group(valueGroup);
                if (value == null || value.isEmpty() || isTokenValue(value)) {
                    return matcher.group(0);
                }
                if (rule.username && RedactionContext.isAllowedUsername(value)) {
                    return matcher.group(0);
                }
                String token;
                if (rule.hostTyped) {
                    String trimmed = value.trim();
                    Integer prefix = null;
                    if (IpAddressUtil.parseIpv4(trimmed) != null) {
                        token = context.addressToken(trimmed, false, prefix);
                    } else if (IpAddressUtil.parseIpv6(trimmed) != null) {
                        token = context.addressToken(trimmed, true, prefix);
                    } else {
                        token = context.tokenFor(RedactionContext.Category.HOST, value);
                        context.count(RedactionContext.Category.HOST, 1);
                    }
                } else {
                    token = context.tokenFor(rule.category, value);
                    context.count(rule.category, 1);
                }
                StringBuilder replacement = new StringBuilder(matcher.group(1));
                if (matcher.group(2) != null) {
                    replacement.append('"').append(token).append('"');
                } else if (matcher.group(3) != null) {
                    replacement.append('\'').append(token).append('\'');
                } else {
                    replacement.append(token);
                }
                return replacement.toString();
            });
        }
        return result;
    }

    private String redactIpv6(String text) {
        String result = replaceGrouped(IPV6_BRACKETED, text, (matcher) -> {
            String inner = matcher.group(1);
            String zone = "";
            int zoneIndex = inner.indexOf('%');
            if (zoneIndex >= 0) {
                zone = inner.substring(zoneIndex);
                inner = inner.substring(0, zoneIndex);
            }
            byte[] parsed = IpAddressUtil.parseIpv6(inner);
            if (parsed == null) {
                return matcher.group(0);
            }
            String canonical = IpAddressUtil.canonicalIpv6(parsed);
            if (IpAddressUtil.isIpv6Literal(canonical)) {
                return matcher.group(0);
            }
            Integer prefix = parsePrefix(matcher.group(3), 128);
            String token = context.addressToken(inner, true, prefix);
            return "[" + token + "]" + (matcher.group(2) != null ? ":" + matcher.group(2) : "");
        });
        Matcher matcher = IPV6_CANDIDATE.matcher(result);
        StringBuilder builder = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            IpCandidate candidate = trimIpv6Candidate(matcher.group(1));
            String raw = candidate.value;
            if (raw.isEmpty()) {
                continue;
            }
            String withoutZone = raw;
            int zoneIndex = withoutZone.indexOf('%');
            if (zoneIndex >= 0) {
                withoutZone = withoutZone.substring(0, zoneIndex);
            }
            byte[] parsed = IpAddressUtil.parseIpv6(withoutZone);
            if (parsed == null) {
                continue;
            }
            String canonical = IpAddressUtil.canonicalIpv6(parsed);
            if (IpAddressUtil.isIpv6Literal(canonical)) {
                continue;
            }
            Integer prefix = parsePrefix(matcher.group(2), 128);
            String token = context.addressToken(withoutZone, true, prefix);
            builder.append(result, last, matcher.start()).append(token).append(candidate.trailing);
            last = matcher.end();
        }
        builder.append(result, last, result.length());
        return builder.toString();
    }

    private String redactIpv4(String text) {
        Matcher matcher = IPV4.matcher(text);
        StringBuilder builder = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String raw = matcher.group(1);
            byte[] parsed = IpAddressUtil.parseIpv4(raw);
            if (parsed == null) {
                continue;
            }
            String canonical = IpAddressUtil.canonicalIpv4(parsed);
            if (IpAddressUtil.isIpv4Literal(canonical)) {
                continue;
            }
            Integer prefix = parsePrefix(matcher.group(2), 32);
            String token = context.addressToken(raw, false, prefix);
            builder.append(text, last, matcher.start()).append(token);
            last = matcher.end();
        }
        builder.append(text, last, text.length());
        return builder.toString();
    }

    private static Integer parsePrefix(String group, int max) {
        if (group == null) {
            return null;
        }
        try {
            int value = Integer.parseInt(group);
            if (value < 0 || value > max) {
                return null;
            }
            return value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String redactMacs(String text) {
        String result = replaceMacs(MAC_COLON_DASH, text);
        return replaceMacs(MAC_DOTTED, result);
    }

    private String replaceMacs(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder builder = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String raw = matcher.group(1);
            String before = text.substring(Math.max(0, matcher.start() - 48), matcher.start());
            int lineStart = before.lastIndexOf('\n');
            if (lineStart >= 0) {
                before = before.substring(lineStart + 1);
            }
            boolean bssid = BSSID_CONTEXT.matcher(before).find();
            String token = context.macToken(raw, bssid);
            builder.append(text, last, matcher.start()).append(token);
            last = matcher.end();
        }
        builder.append(text, last, text.length());
        return builder.toString();
    }

    private String redactEmails(String text) {
        Matcher matcher = EMAIL.matcher(text);
        StringBuilder builder = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String raw = matcher.group();
            String token = context.tokenFor(RedactionContext.Category.EMAIL, raw);
            context.count(RedactionContext.Category.EMAIL, 1);
            builder.append(text, last, matcher.start()).append(token);
            last = matcher.end();
        }
        builder.append(text, last, text.length());
        return builder.toString();
    }

    private String redactSsids(String text) {
        String result = replaceGrouped(SSID_QUOTED, text, (matcher) -> {
            boolean single = matcher.group(2).startsWith("'");
            String value = single ? matcher.group(3) : matcher.group(4);
            if (value == null || value.isEmpty() || isTokenValue(value)) {
                return matcher.group(0);
            }
            String token = context.tokenFor(RedactionContext.Category.SSID, value);
            context.count(RedactionContext.Category.SSID, 1);
            return matcher.group(1) + (single ? "'" + token + "'" : "\"" + token + "\"");
        });
        result = replaceGrouped(SSID, result, (matcher) -> {
            int group = matcher.group(2) != null ? 2 : (matcher.group(3) != null ? 3 : 4);
            String value = matcher.group(group);
            if (value == null || value.isEmpty() || isTokenValue(value)) {
                return matcher.group(0);
            }
            if (group == 4) {
                String[] parts = splitTrailingPunctuation(value);
                if (parts[0].isEmpty() || isTokenValue(parts[0])) {
                    return matcher.group(0);
                }
                String token = context.tokenFor(RedactionContext.Category.SSID, parts[0]);
                context.count(RedactionContext.Category.SSID, 1);
                return matcher.group(1) + token + parts[1];
            }
            String token = context.tokenFor(RedactionContext.Category.SSID, value);
            context.count(RedactionContext.Category.SSID, 1);
            if (matcher.group(2) != null) {
                return matcher.group(1) + "'" + token + "'";
            }
            return matcher.group(1) + "\"" + token + "\"";
        });
        return replaceGrouped(SSID_BARE, result, (matcher) -> {
            String value = matcher.group(2);
            if (value == null || value.isEmpty()) {
                return matcher.group(0);
            }
            String[] parts = splitTrailingPunctuation(value);
            String core = parts[0];
            if (core.isEmpty() || isTokenValue(core)
                    || SSID_STOPWORDS.contains(core.toLowerCase(Locale.ROOT))) {
                return matcher.group(0);
            }
            String token = context.tokenFor(RedactionContext.Category.SSID, core);
            context.count(RedactionContext.Category.SSID, 1);
            return matcher.group(1) + token + parts[1];
        });
    }

    private static String[] splitTrailingPunctuation(String value) {
        int end = value.length();
        while (end > 0 && ".,:;!?".indexOf(value.charAt(end - 1)) >= 0) {
            end--;
        }
        return new String[]{value.substring(0, end), value.substring(end)};
    }

    static boolean isFqdnMatch(String text, int start, String value) {
        if (isJvmPropertyName(text, start)) {
            return false;
        }
        return isFqdnCandidate(value);
    }

    // JVM system property names (-Dkey.path=value or "-D key.path=value") look
    // like dotted hostnames but are configuration identifiers, not hosts. Only
    // the property-name token is excluded: values after '=' (including
    // "-Dhost=evil.example.com") are still treated as potential hostnames.
    static boolean isJvmPropertyName(String text, int matchStart) {
        if (text == null || matchStart < 0 || matchStart > text.length()) {
            return false;
        }
        int start = matchStart;
        while (start > 0 && isFqdnTokenChar(text.charAt(start - 1))) {
            start--;
        }
        int end = matchStart;
        while (end < text.length() && isFqdnTokenChar(text.charAt(end))) {
            end++;
        }
        String token = text.substring(start, end);
        if (token.startsWith("-D") && token.length() > 2 && isArgBoundary(text, start - 1)) {
            return true;
        }
        int j = start - 1;
        while (j >= 0 && (Character.isWhitespace(text.charAt(j))
                || text.charAt(j) == '\'' || text.charAt(j) == '"')) {
            j--;
        }
        return j >= 1 && text.charAt(j) == 'D' && text.charAt(j - 1) == '-'
                && isArgBoundary(text, j - 2) && followedByAssignment(text, end);
    }

    private static boolean followedByAssignment(String text, int end) {
        int i = end;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t'
                || text.charAt(i) == '\'' || text.charAt(i) == '"')) {
            i++;
        }
        return i < text.length() && text.charAt(i) == '=';
    }

    private static boolean isFqdnTokenChar(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '.' || c == '_' || c == '-';
    }

    private static boolean isArgBoundary(String text, int index) {
        if (index < 0) {
            return true;
        }
        char c = text.charAt(index);
        return !(Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '-');
    }

    static boolean isFqdnCandidate(String value) {
        String trimmed = value;
        while (trimmed.endsWith(".")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.isEmpty() || ALLOWED_HOSTS.contains(lower)) {
            return false;
        }
        int dot = trimmed.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        if (lower.matches("\\d+(?:\\.\\d+)+")) {
            return false;
        }
        String lastLabel = lower.substring(dot + 1);
        if (!lastLabel.matches(".*[a-z].*") || lastLabel.matches("\\d+") || lastLabel.matches("\\d+[z]")) {
            return false;
        }
        // Reject only camelCase/PascalCase compounds whose uppercase appears
        // after index 0 (JVM property/class names such as "launchMechanism",
        // "ProcessImpl", "numDirectArenas"). ALL-CAPS and simple Capitalized
        // TLD-style labels ("COM", "Com", "Example", "Local", "Network", "Lan")
        // are real host shapes and must stay detected. Special-use hostname
        // suffixes with compound spelling ("LocalDomain") are accepted
        // case-insensitively.
        String rawLastLabel = trimmed.substring(dot + 1);
        if (isInternalCamelCompound(rawLastLabel)
                && !KNOWN_HOST_SUFFIXES.contains(lastLabel)) {
            return false;
        }
        return !EXCLUDED_EXTENSIONS.contains(lastLabel);
    }

    // Special-use/known hostname suffixes that legitimately look like a
    // camelCase compound when capitalized (checked lowercase).
    private static final Set<String> KNOWN_HOST_SUFFIXES = new HashSet<>(Arrays.asList(
            "localdomain"));

    private static boolean isInternalCamelCompound(String label) {
        if (label == null || label.isEmpty()) {
            return false;
        }
        boolean hasUpper = false;
        boolean hasLower = false;
        boolean upperAfterFirst = false;
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                hasUpper = true;
                if (i > 0) {
                    upperAfterFirst = true;
                }
            } else if (c >= 'a' && c <= 'z') {
                hasLower = true;
            }
        }
        return hasUpper && hasLower && upperAfterFirst;
    }

    private String redactFqdns(String text) {
        Matcher matcher = FQDN.matcher(text);
        StringBuilder builder = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String raw = matcher.group();
            if (!isFqdnMatch(text, matcher.start(), raw)) {
                continue;
            }
            String token = context.tokenFor(RedactionContext.Category.HOST, raw);
            context.count(RedactionContext.Category.HOST, 1);
            builder.append(text, last, matcher.start()).append(token);
            last = matcher.end();
        }
        builder.append(text, last, text.length());
        return builder.toString();
    }

    private String redactUsernames(String text) {
        String result = replaceGrouped(FOR_USER, text, usernameReplacement());
        result = replaceGrouped(SESSION_USER, result, usernameReplacement());
        result = replaceGrouped(USER_KEY, result, usernameReplacement());
        result = replaceGrouped(HOME_PATH, result, usernameReplacement());
        return result;
    }

    private java.util.function.Function<Matcher, String> usernameReplacement() {
        return (matcher) -> {
            String value = matcher.group(2);
            if (value == null || value.isEmpty() || isTokenValue(value)
                    || RedactionContext.isAllowedUsername(value)) {
                return matcher.group(0);
            }
            String token = context.tokenFor(RedactionContext.Category.USER, value);
            context.count(RedactionContext.Category.USER, 1);
            return matcher.group(1) + token;
        };
    }

    private String redactOpenvpnPaths(String text) {
        return replaceGrouped(OPENVPN_PATH, text, (matcher) -> {
            String value = matcher.group(2);
            if (value == null || value.isEmpty() || value.equals("..") || value.equals(".") || isTokenValue(value)) {
                return matcher.group(0);
            }
            String token = context.tokenFor(RedactionContext.Category.FILE, value);
            context.count(RedactionContext.Category.FILE, 1);
            return matcher.group(1) + token;
        });
    }

    private boolean isInsideEmittedToken(String text, int start, int end) {
        int left = start;
        while (left > 0 && isTokenChar(text.charAt(left - 1))) {
            left--;
        }
        int right = end;
        while (right < text.length() && isTokenChar(text.charAt(right))) {
            right++;
        }
        String chunk = text.substring(left, right);
        if (context.isEmittedToken(chunk)) {
            return true;
        }
        if (left > 0 && right < text.length() && text.charAt(left - 1) == '[' && text.charAt(right) == ']') {
            return context.isEmittedToken(text.substring(left - 1, right + 1));
        }
        return false;
    }

    private static boolean isTokenChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '/';
    }

    private String redactKnownValues(String text) {
        String result = text;
        String lower = result.toLowerCase(Locale.ROOT);
        for (RedactionContext.KnownValue value : context.replaceableKnownValues()) {
            String raw = value.getRaw();
            String canonical = value.getCanonical();
            if (raw.length() < 2 || !lower.contains(canonical)) {
                continue;
            }
            boolean strict = context.hasStrictTokenBoundary(canonical);
            String leftBoundary = strict ? "(?<![A-Za-z0-9_-])" : "(?<![A-Za-z0-9])";
            String rightBoundary = strict ? "(?![A-Za-z0-9_-])" : "(?![A-Za-z0-9])";
            Pattern pattern = Pattern.compile(
                    leftBoundary + Pattern.quote(raw) + rightBoundary,
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            Matcher matcher = pattern.matcher(result);
            StringBuilder builder = new StringBuilder();
            int last = 0;
            boolean changed = false;
            while (matcher.find()) {
                if (!strict && isInsideEmittedToken(result, matcher.start(), matcher.end())) {
                    continue;
                }
                changed = true;
                builder.append(result, last, matcher.start()).append(value.getToken());
                context.count(value.getCategory(), 1);
                last = matcher.end();
            }
            if (changed) {
                builder.append(result, last, result.length());
                result = builder.toString();
                lower = result.toLowerCase(Locale.ROOT);
            }
        }
        return result;
    }

    static boolean isTokenValue(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed)) {
            return true;
        }
        return TOKEN_VALUE.matcher(trimmed).matches();
    }

    private static String replaceGrouped(Pattern pattern, String text, java.util.function.Function<Matcher, String> replacer) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder builder = new StringBuilder();
        int last = 0;
        boolean changed = false;
        while (matcher.find()) {
            String replacement = replacer.apply(matcher);
            builder.append(text, last, matcher.start()).append(replacement);
            last = matcher.end();
            changed = true;
        }
        if (!changed) {
            return text;
        }
        builder.append(text, last, text.length());
        return builder.toString();
    }

    // ---- residual verification delegates to the independent scanner ----

    Set<String> findResidualCategories(String text, String entryName) {
        return findResidualCategories(text, entryName, true);
    }

    Set<String> findResidualCategories(String text, String entryName, boolean checkKnownValues) {
        return IndependentResidualScanner.scan(text, entryName, context, checkKnownValues);
    }

    Set<String> findGeneratedResidualCategories(String text) {
        return IndependentResidualScanner.scanGenerated(text);
    }
}
