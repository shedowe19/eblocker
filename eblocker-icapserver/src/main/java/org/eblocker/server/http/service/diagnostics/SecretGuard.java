package org.eblocker.server.http.service.diagnostics;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Always-on secret exclusion pass. Never retains or logs matched secret text.
 */
public final class SecretGuard {
    public static final String REPLACEMENT = "[excluded-secret]";

    private static final Pattern KEY_BLOCK = Pattern.compile(
            "-----BEGIN [A-Za-z0-9 ]*(?:PRIVATE KEY|STATIC KEY)[A-Za-z0-9 ]*-----"
                    + "[\\s\\S]*?"
                    + "-----END [A-Za-z0-9 ]*(?:PRIVATE KEY|STATIC KEY)[A-Za-z0-9 ]*-----",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern KEY_BLOCK_UNCLOSED = Pattern.compile(
            "-----BEGIN [A-Za-z0-9 ]*(?:PRIVATE KEY|STATIC KEY)[A-Za-z0-9 ]*-----[\\s\\S]*",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern AUTHORIZATION_BEARER = Pattern.compile(
            "(?i)(Authorization\\s*:\\s*(?:Bearer|Basic)\\s+)(?!\\[excluded-secret\\])([^\\s\"']+)");

    private static final Pattern JWT = Pattern.compile(
            "\\beyJ[A-Za-z0-9_-]*\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");

    private static final String CREDENTIAL_KEYS = String.join("|",
            "access[\\s_-]*token",
            "refresh[\\s_-]*token",
            "auth[\\s_-]*token",
            "system[\\s_-]*token",
            "client[\\s_-]*secret",
            "device[\\s_-]*registration[\\s_-]*(?:key|secret|token)",
            "registration[\\s_-]*(?:secret|key|token)",
            "device[\\s_-]*credentials",
            "license[\\s_-]*credentials",
            "key[\\s_-]*store[\\s_-]*password",
            "keystore[\\s_-]*password",
            "api[\\s_-]*secret",
            "device[\\s_-]*secret",
            "license[\\s_-]*(?:key|secret)",
            "wpa[\\s_-]*passphrase",
            "wpa[\\s_-]*(?:psk|key)",
            "wifi[\\s_-]*(?:psk|key|passphrase)",
            "pre[\\s_-]*shared[\\s_-]*key",
            "preshared[\\s_-]*key",
            "api[\\s_-]*key",
            "passphrase",
            "password",
            "passwd",
            "token",
            "psk",
            "secret");

    private static final Pattern CREDENTIAL = Pattern.compile(
            "(?i)(?<![A-Za-z0-9])(\"?)(" + CREDENTIAL_KEYS + ")(\\1)(\\s*[=:]\\s*)"
                    + "(?![\"']?\\[excluded-secret\\])"
                    + "(?:\"(?:[^\"\\\\]|\\\\.)*\"|'[^']*'|[^\\s,;&\"'}]+)");

    private SecretGuard() {
    }

    public static final class Result {
        private final byte[] content;
        private final int redactions;

        public Result(byte[] content, int redactions) {
            this.content = content;
            this.redactions = redactions;
        }

        public byte[] getContent() {
            return content;
        }

        public int getRedactions() {
            return redactions;
        }

        public boolean isModified() {
            return redactions > 0;
        }
    }

    public static boolean isKeyMaterialFileName(String entryName) {
        if (entryName == null) {
            return false;
        }
        String normalized = entryName.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String name = (slash >= 0 ? normalized.substring(slash + 1) : normalized).toLowerCase(Locale.ROOT);
        return name.endsWith(".key") || name.endsWith(".pem") || name.endsWith(".p12") || name.endsWith("-key.txt");
    }

    public static boolean isEntirelyKeyMaterial(byte[] content) {
        if (content == null || content.length == 0) {
            return false;
        }
        return isEntirelyKeyMaterial(new String(content, StandardCharsets.ISO_8859_1));
    }

    private static boolean isEntirelyKeyMaterial(String text) {
        if (text.trim().isEmpty()) {
            return false;
        }
        Matcher matcher = KEY_BLOCK.matcher(text);
        boolean found = false;
        StringBuilder remainder = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            found = true;
            remainder.append(text, last, matcher.start());
            last = matcher.end();
        }
        remainder.append(text, last, text.length());
        if (found) {
            return remainder.toString().trim().isEmpty();
        }
        String trimmed = text.trim();
        return KEY_BLOCK_UNCLOSED.matcher(trimmed).matches();
    }

    public static boolean isKeyMaterialEntry(String entryName, byte[] content) {
        return isKeyMaterialFileName(entryName) || isEntirelyKeyMaterial(content);
    }

    public static Result sanitize(String content, String systemToken) {
        if (content == null) {
            return new Result(new byte[0], 0);
        }
        return sanitize(content.getBytes(StandardCharsets.UTF_8), systemToken);
    }

    public static Result sanitize(byte[] content, String systemToken) {
        if (content == null || content.length == 0) {
            return new Result(new byte[0], 0);
        }
        String text = new String(content, StandardCharsets.ISO_8859_1);
        int[] count = {0};
        text = redactKeyBlocks(text, count);
        text = redactAuthorizationBearer(text, count);
        text = redactJwt(text, count);
        text = redactCredentials(text, count);
        text = replaceLiteral(text, systemToken, count);
        if (count[0] == 0) {
            return new Result(content, 0);
        }
        return new Result(text.getBytes(StandardCharsets.ISO_8859_1), count[0]);
    }

    private static String redactKeyBlocks(String text, int[] count) {
        String result = replaceWhole(KEY_BLOCK, text, count);
        return replaceWhole(KEY_BLOCK_UNCLOSED, result, count);
    }

    private static String replaceWhole(Pattern pattern, String text, int[] count) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(builder, Matcher.quoteReplacement(REPLACEMENT));
            count[0]++;
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    private static String redactAuthorizationBearer(String text, int[] count) {
        Matcher matcher = AUTHORIZATION_BEARER.matcher(text);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(builder, Matcher.quoteReplacement(matcher.group(1) + REPLACEMENT));
            count[0]++;
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    private static String redactJwt(String text, int[] count) {
        return replaceWhole(JWT, text, count);
    }

    private static String redactCredentials(String text, int[] count) {
        Matcher matcher = CREDENTIAL.matcher(text);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            String replacement = matcher.group(1) + matcher.group(2) + matcher.group(1)
                    + matcher.group(4) + REPLACEMENT;
            matcher.appendReplacement(builder, Matcher.quoteReplacement(replacement));
            count[0]++;
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    private static String replaceLiteral(String text, String literal, int[] count) {
        if (literal == null || literal.isEmpty() || literal.equals(REPLACEMENT)) {
            return text;
        }
        int index = text.indexOf(literal);
        if (index < 0) {
            return text;
        }
        StringBuilder builder = new StringBuilder(text.length());
        int last = 0;
        while (index >= 0) {
            builder.append(text, last, index).append(REPLACEMENT);
            last = index + literal.length();
            count[0]++;
            index = text.indexOf(literal, last);
        }
        builder.append(text, last, text.length());
        return builder.toString();
    }
}
