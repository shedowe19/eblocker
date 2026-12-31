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
            "log", "txt", "json", "tsv", "csv", "xml", "html", "htm", "md", "conf", "cfg", "ini",
            "properties", "service", "socket", "timer", "target", "mount", "slice", "scope", "path",
            "automount", "swap", "device", "pem", "key", "crt", "cert", "der", "p12", "gz", "xz",
            "zip", "jar", "sh", "py", "list", "rules", "pid", "lock", "state", "cache", "db", "sqlite",
            "bin", "so", "class", "java", "yaml", "yml", "js", "css", "vue", "map", "dat", "sa",
            "history", "term", "old", "bak", "tmp", "swp", "ovpn", "lease", "leases", "localdomain",
            "instance", "settings", "stats", "ipv4", "ipv6", "system", "journal", "last",
            "certvalidator", "apt", "updates", "install", "recover", "dns", "firewall", "tasks",
            "logs", "network", "openvpn", "d", "h", "c", "o", "a"));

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

    private static final Pattern FQDN = Pattern.compile(
            "(?<![A-Za-z0-9._-])(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z]{2,24}"
                    + "(?![A-Za-z0-9_-])");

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
        return replaceGrouped(SSID, result, (matcher) -> {
            int group = matcher.group(2) != null ? 2 : (matcher.group(3) != null ? 3 : 4);
            String value = matcher.group(group);
            if (value == null || value.isEmpty() || isTokenValue(value)) {
                return matcher.group(0);
            }
            String token = context.tokenFor(RedactionContext.Category.SSID, value);
            context.count(RedactionContext.Category.SSID, 1);
            if (matcher.group(2) != null) {
                return matcher.group(1) + "'" + token + "'";
            }
            if (matcher.group(3) != null) {
                return matcher.group(1) + "\"" + token + "\"";
            }
            return matcher.group(1) + token;
        });
    }

    private static boolean isFqdnCandidate(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".")) {
            lower = lower.substring(0, lower.length() - 1);
        }
        if (ALLOWED_HOSTS.contains(lower)) {
            return false;
        }
        int dot = lower.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        return !EXCLUDED_EXTENSIONS.contains(lower.substring(dot + 1));
    }

    private String redactFqdns(String text) {
        Matcher matcher = FQDN.matcher(text);
        StringBuilder builder = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String raw = matcher.group();
            if (!isFqdnCandidate(raw)) {
                continue;
            }
            int start = matcher.start();
            if (start > 0) {
                char before = text.charAt(start - 1);
                if (before == '/' || before == '\\' || before == '@') {
                    continue;
                }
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

    private String redactKnownValues(String text) {
        String result = text;
        String lower = result.toLowerCase(Locale.ROOT);
        for (RedactionContext.KnownValue value : context.replaceableKnownValues()) {
            String raw = value.getRaw();
            String canonical = value.getCanonical();
            if (raw.length() < 2 || !lower.contains(canonical)) {
                continue;
            }
            Pattern pattern = Pattern.compile(
                    "(?<![A-Za-z0-9._:-])" + Pattern.quote(raw) + "(?![A-Za-z0-9._:-])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            Matcher matcher = pattern.matcher(result);
            StringBuilder builder = new StringBuilder();
            int last = 0;
            boolean changed = false;
            while (matcher.find()) {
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

    // ---- residual verification (detect-only; never emits raw values) ----

    Set<String> findResidualCategories(String text, String entryName) {
        return findResidualCategories(text, entryName, true);
    }

    Set<String> findResidualCategories(String text, String entryName, boolean checkKnownValues) {
        Set<String> findings = new LinkedHashSet<>();
        if (text == null || text.isEmpty()) {
            return findings;
        }
        if (URL.matcher(text).find()) {
            findings.add("url");
        }
        if (hasResidualIpv6(text)) {
            findings.add("ipv6");
        }
        if (hasResidualIpv4(text)) {
            findings.add("ipv4");
        }
        if (MAC_COLON_DASH.matcher(text).find() || MAC_DOTTED.matcher(text).find()) {
            findings.add("mac");
        }
        if (EMAIL.matcher(text).find()) {
            findings.add("email");
        }
        if (hasResidualSsid(text)) {
            findings.add("ssid");
        }
        if (hasResidualKeyedValue(text)) {
            findings.add("identifier");
        }
        if (hasResidualFqdn(text)) {
            findings.add("host");
        }
        if (hasResidualUsername(text, entryName)) {
            findings.add("user");
        }
        if (hasResidualOpenvpnPath(text)) {
            findings.add("file");
        }
        if (checkKnownValues && hasResidualKnownValue(text)) {
            findings.add("known_value");
        }
        return findings;
    }

    Set<String> findGeneratedResidualCategories(String text) {
        Set<String> findings = new LinkedHashSet<>();
        if (text == null || text.isEmpty()) {
            return findings;
        }
        if (URL.matcher(text).find()) {
            findings.add("url");
        }
        if (hasResidualIpv6(text)) {
            findings.add("ipv6");
        }
        if (hasResidualIpv4(text)) {
            findings.add("ipv4");
        }
        if (MAC_COLON_DASH.matcher(text).find() || MAC_DOTTED.matcher(text).find()) {
            findings.add("mac");
        }
        if (EMAIL.matcher(text).find()) {
            findings.add("email");
        }
        if (hasResidualFqdn(text)) {
            findings.add("host");
        }
        return findings;
    }

    private boolean hasResidualIpv6(String text) {
        Matcher bracketed = IPV6_BRACKETED.matcher(text);
        while (bracketed.find()) {
            String inner = bracketed.group(1);
            int zone = inner.indexOf('%');
            if (zone >= 0) {
                inner = inner.substring(0, zone);
            }
            byte[] parsed = IpAddressUtil.parseIpv6(inner);
            if (parsed != null && !IpAddressUtil.isIpv6Literal(IpAddressUtil.canonicalIpv6(parsed))) {
                return true;
            }
        }
        Matcher matcher = IPV6_CANDIDATE.matcher(text);
        while (matcher.find()) {
            String raw = trimIpv6Candidate(matcher.group(1)).value;
            int zone = raw.indexOf('%');
            if (zone >= 0) {
                raw = raw.substring(0, zone);
            }
            byte[] parsed = IpAddressUtil.parseIpv6(raw);
            if (parsed != null && !IpAddressUtil.isIpv6Literal(IpAddressUtil.canonicalIpv6(parsed))) {
                return true;
            }
        }
        return false;
    }

    private boolean hasResidualIpv4(String text) {
        Matcher matcher = IPV4.matcher(text);
        while (matcher.find()) {
            byte[] parsed = IpAddressUtil.parseIpv4(matcher.group(1));
            if (parsed != null && !IpAddressUtil.isIpv4Literal(IpAddressUtil.canonicalIpv4(parsed))) {
                return true;
            }
        }
        return false;
    }

    private boolean hasResidualSsid(String text) {
        Matcher quoted = SSID_QUOTED.matcher(text);
        while (quoted.find()) {
            boolean single = quoted.group(2).startsWith("'");
            String value = single ? quoted.group(3) : quoted.group(4);
            if (value != null && !value.isEmpty() && !isTokenValue(value)) {
                return true;
            }
        }
        Matcher matcher = SSID.matcher(text);
        while (matcher.find()) {
            int group = matcher.group(2) != null ? 2 : (matcher.group(3) != null ? 3 : 4);
            String value = matcher.group(group);
            if (value != null && !value.isEmpty() && !isTokenValue(value)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasResidualKeyedValue(String text) {
        for (KeyedRule rule : KEYED_RULES) {
            Matcher matcher = rule.pattern.matcher(text);
            while (matcher.find()) {
                int valueGroup = matcher.group(2) != null ? 2 : (matcher.group(3) != null ? 3 : 4);
                String value = matcher.group(valueGroup);
                if (value != null && !value.isEmpty() && !isTokenValue(value)
                        && !(rule.username && RedactionContext.isAllowedUsername(value))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasResidualFqdn(String text) {
        Matcher matcher = FQDN.matcher(text);
        while (matcher.find()) {
            String raw = matcher.group();
            if (!isFqdnCandidate(raw)) {
                continue;
            }
            int start = matcher.start();
            if (start > 0) {
                char before = text.charAt(start - 1);
                if (before == '/' || before == '\\' || before == '@') {
                    continue;
                }
            }
            return true;
        }
        return false;
    }

    private boolean hasResidualUsername(String text, String entryName) {
        for (Pattern pattern : new Pattern[]{FOR_USER, SESSION_USER, USER_KEY, HOME_PATH}) {
            Matcher matcher = pattern.matcher(text);
            while (matcher.find()) {
                String value = matcher.group(2);
                if (value != null && !value.isEmpty() && !isTokenValue(value)
                        && !RedactionContext.isAllowedUsername(value)) {
                    return true;
                }
            }
        }
        if (entryName != null && entryName.endsWith("last.txt")) {
            for (String line : text.split("\n", -1)) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                String first = line.trim().split("\\s+", 2)[0];
                if (!isTokenValue(first) && !RedactionContext.isAllowedUsername(first)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasResidualOpenvpnPath(String text) {
        Matcher matcher = OPENVPN_PATH.matcher(text);
        while (matcher.find()) {
            String value = matcher.group(2);
            if (value != null && !value.isEmpty() && !value.equals("..") && !value.equals(".")
                    && !isTokenValue(value)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasResidualKnownValue(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (RedactionContext.KnownValue value : context.verifiableKnownValues()) {
            String canonical = value.getCanonical();
            if (canonical.length() < 3 || !lower.contains(canonical)) {
                continue;
            }
            Pattern pattern = Pattern.compile(
                    "(?<![A-Za-z0-9._:-])" + Pattern.quote(value.getRaw()) + "(?![A-Za-z0-9._:-])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            if (pattern.matcher(text).find()) {
                return true;
            }
        }
        return false;
    }
}
