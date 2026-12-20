/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.lists.easylist;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Adapts modern uBlock Origin and AdGuard filter syntax to the subset supported
 * by the eBlocker EasyList parser. Rules that rely on unsupported transformations
 * or cosmetic options are dropped instead of being turned into broken or overly
 * broad blocking rules.
 */
public final class EasyListLineNormalizer {

    private static final Pattern OPTION_LIST_PATTERN = Pattern.compile(
            "~?[A-Za-z0-9_-]+(?:=[^,]*)?(?:,~?[A-Za-z0-9_-]+(?:=[^,]*)?)*");

    private static final Set<String> BOOLEAN_OPTIONS = new HashSet<>(Arrays.asList(
            "third-party", "script", "image", "stylesheet", "object", "xmlhttprequest",
            "object-subrequest", "subdocument", "ping", "websocket", "document", "elemhide",
            "generichide", "genericblock", "other", "collapse", "popup", "webrtc", "media", "font"));

    private static final Set<String> UNSUPPORTED_RULE_OPTIONS = new HashSet<>(Arrays.asList(
            "badfilter", "generichide", "elemhide", "genericblock", "specifichide", "ghide", "ehide",
            "removeparam", "queryprune", "urlskip", "permissions", "uritransform", "removeheader",
            "cookie", "set-cookie", "replace"));

    private static final Set<String> METADATA_OPTIONS = new HashSet<>(Arrays.asList(
            "important", "match-case", "reason"));

    private static final Set<String> ALIAS_OPTIONS = new HashSet<>(Arrays.asList(
            "3p", "1p", "strict3p", "strict1p", "doc", "xhr", "frame", "css"));

    private static final Set<String> CONDITION_OPTIONS = new HashSet<>(Arrays.asList(
            "all", "csp", "domain", "from", "redirect", "redirect-rule"));

    private static final List<String> COSMETIC_MARKERS = Arrays.asList(
            "##", "#@#", "#?#", "#$#", "#%#", "#@?#", "#@$#", "#@%#");

    private EasyListLineNormalizer() {
    }

    /**
     * Normalizes a single EasyList line. Returns {@code null} if the line should
     * be dropped because it cannot be represented safely by the parser.
     */
    public static String normalize(String line) {
        if (line == null || line.trim().isEmpty()) {
            return null;
        }
        if (line.startsWith("[")) {
            return line;
        }
        if (line.startsWith("!")) {
            // Upstream lists occasionally document commented-out rules containing unsupported modifiers.
            return line.contains("ipaddress=") ? null : line;
        }
        for (String marker : COSMETIC_MARKERS) {
            if (line.contains(marker)) {
                return line;
            }
        }

        int dollar = findOptionSeparator(line);
        if (dollar < 0) {
            return line;
        }
        String optionString = line.substring(dollar + 1);
        String pattern = line.substring(0, dollar);
        String[] rawOptions = optionString.split(",", -1);
        boolean knownOptionPresent = false;
        boolean assignmentPresent = false;
        for (String rawOption : rawOptions) {
            String option = rawOption.trim();
            if (option.isEmpty()) {
                return line;
            }
            knownOptionPresent |= isKnownOption(option);
            assignmentPresent |= option.contains("=");
        }
        if (!knownOptionPresent && !assignmentPresent) {
            return line;
        }

        List<String> options = new ArrayList<>();
        for (String rawOption : rawOptions) {
            String option = rawOption.trim();
            boolean negated = option.startsWith("~");
            String body = negated ? option.substring(1) : option;
            String name = body.contains("=") ? body.substring(0, body.indexOf('=')) : body;

            if (UNSUPPORTED_RULE_OPTIONS.contains(name)) {
                return null;
            }
            if ("redirect".equals(name) || "redirect-rule".equals(name)) {
                if (negated) {
                    return null;
                }
                continue;
            }
            if ("all".equals(name)) {
                if (negated) {
                    return null;
                }
                continue;
            }
            if (METADATA_OPTIONS.contains(name)) {
                if (negated) {
                    return null;
                }
                continue;
            }

            String normalized = normalizeOption(option);
            if (!isParserSupportedOption(normalized)) {
                return null;
            }
            options.add(normalized);
        }

        if (pattern.isEmpty()) {
            boolean hasCsp = options.stream().anyMatch(option -> option.startsWith("csp="));
            if (!hasCsp) {
                return null;
            }
        }
        pattern = escapeRegexBraces(pattern);
        if (options.isEmpty()) {
            return pattern;
        }
        if (isMatchAllDocumentRule(pattern, options)) {
            return null;
        }
        return pattern + "$" + String.join(",", options);
    }

    private static boolean isMatchAllDocumentRule(String pattern, List<String> options) {
        if (!"*".equals(pattern)) {
            return false;
        }
        boolean blocksDocument = options.contains("document");
        boolean restrictedToDomain = options.stream().anyMatch(option -> option.startsWith("domain="));
        return blocksDocument && !restrictedToDomain;
    }

    private static int findOptionSeparator(String line) {
        for (int i = line.indexOf('$'); i >= 0; i = line.indexOf('$', i + 1)) {
            String suffix = line.substring(i + 1);
            if (OPTION_LIST_PATTERN.matcher(suffix).matches() || looksLikeOptionListStart(suffix)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean looksLikeOptionListStart(String suffix) {
        int comma = suffix.indexOf(',');
        String first = comma >= 0 ? suffix.substring(0, comma) : suffix;
        if (first.isEmpty() || first.startsWith("/") || first.startsWith("|")) {
            return false;
        }
        boolean negated = first.startsWith("~");
        String body = negated ? first.substring(1) : first;
        if (body.contains("=")) {
            String name = body.substring(0, body.indexOf('='));
            return !name.isEmpty() && name.matches("[A-Za-z0-9_-]+");
        }
        return isKnownOption(first);
    }

    private static String escapeRegexBraces(String pattern) {
        String body = pattern.startsWith("@@") ? pattern.substring(2) : pattern;
        if (body.startsWith("/") && body.endsWith("/")) {
            return pattern;
        }
        if (!body.startsWith("|") && !body.contains("^") && !body.contains("*")) {
            return pattern;
        }
        StringBuilder escaped = new StringBuilder(pattern.length() + 4);
        char previous = 0;
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if ((c == '{' || c == '}') && previous != '\\') {
                escaped.append('\\');
            }
            escaped.append(c);
            previous = c;
        }
        return escaped.toString();
    }

    private static boolean isKnownOption(String option) {
        String body = option.startsWith("~") ? option.substring(1) : option;
        String name = body.contains("=") ? body.substring(0, body.indexOf('=')) : body;
        return BOOLEAN_OPTIONS.contains(name)
                || UNSUPPORTED_RULE_OPTIONS.contains(name)
                || METADATA_OPTIONS.contains(name)
                || ALIAS_OPTIONS.contains(name)
                || CONDITION_OPTIONS.contains(name);
    }

    private static String normalizeOption(String option) {
        boolean negated = option.startsWith("~");
        String body = negated ? option.substring(1) : option;

        if (body.startsWith("from=") && !negated) {
            return "domain=" + body.substring("from=".length());
        }

        switch (body) {
            case "3p":
                return negated ? "~third-party" : "third-party";
            case "1p":
                return negated ? "third-party" : "~third-party";
            case "strict3p":
                return negated ? "~third-party" : "third-party";
            case "strict1p":
                return negated ? "third-party" : "~third-party";
            case "doc":
                return negated ? "~document" : "document";
            case "xhr":
                return negated ? "~xmlhttprequest" : "xmlhttprequest";
            case "frame":
                return negated ? "~subdocument" : "subdocument";
            case "css":
                return negated ? "~stylesheet" : "stylesheet";
            default:
                return option;
        }
    }

    private static boolean isParserSupportedOption(String option) {
        boolean negated = option.startsWith("~");
        String body = negated ? option.substring(1) : option;
        if (body.startsWith("csp=")) {
            return !negated && body.length() > "csp=".length();
        }
        if (body.startsWith("domain=")) {
            return !negated && body.length() > "domain=".length();
        }
        if (body.contains("=")) {
            return false;
        }
        return BOOLEAN_OPTIONS.contains(body);
    }
}
