/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.icap.transaction.processor;

import java.net.URI;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Conservative, fail-open detector for HTML forms that submit a password to a
 * foreign registrable domain. Same-domain, subdomain/same-site, relative, empty
 * and missing form actions are allowed.
 */
final class HttpsShieldPhishingDetector {

    private HttpsShieldPhishingDetector() {
    }

    static boolean containsCrossDomainPasswordForm(String html, String pageHost) {
        if (html == null || html.isBlank() || pageHost == null || pageHost.isBlank()) {
            return false;
        }
        String normalizedPageHost = normalizeHost(pageHost);
        if (normalizedPageHost == null) {
            return false;
        }
        TagReader reader = new TagReader(html);
        Tag tag;
        boolean inForm = false;
        String currentAction = null;
        while ((tag = reader.next()) != null) {
            if (tag.closing) {
                if ("form".equals(tag.name)) {
                    inForm = false;
                    currentAction = null;
                }
                continue;
            }
            if ("form".equals(tag.name)) {
                inForm = true;
                currentAction = tag.attributes.get("action");
            } else if ("input".equals(tag.name) && inForm && isPasswordInput(tag.attributes)) {
                if (isCrossDomainAction(currentAction, normalizedPageHost)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isPasswordInput(Map<String, String> attributes) {
        String type = attributes.get("type");
        return type != null && "password".equalsIgnoreCase(type.trim());
    }

    private static boolean isCrossDomainAction(String action, String pageHost) {
        if (action == null) {
            return false;
        }
        String value = decodeHtmlEntities(action).trim();
        if (value.isEmpty()) {
            return false;
        }
        if (value.startsWith("#") || value.startsWith("?")) {
            return false;
        }
        if (value.startsWith("//")) {
            value = "https:" + value;
        } else if (value.startsWith("/")) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            // Relative action such as "login", "login.php" or another scheme: do not block.
            return false;
        }
        try {
            URI uri = URI.create(value);
            String actionHost = uri.getHost();
            if (actionHost == null || actionHost.isBlank()) {
                return false;
            }
            return !HttpsShieldSupport.isSameSiteOrHost(pageHost, actionHost);
        } catch (IllegalArgumentException e) {
            // Unclear/malformed action: fail open.
            return false;
        }
    }

    private static String decodeHtmlEntities(String value) {
        if (value.indexOf('&') < 0) {
            return value;
        }
        return value
                .replaceAll("(?i)&amp;", "&")
                .replaceAll("(?i)&quot;", "\"")
                .replaceAll("(?i)&apos;|&#39;", "'")
                .replaceAll("(?i)&lt;", "<")
                .replaceAll("(?i)&gt;", ">");
    }

    private static String normalizeHost(String host) {
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[") && normalized.endsWith("]") && normalized.length() > 2) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.isEmpty() ? null : normalized;
    }

    private static final class Tag {
        private final String name;
        private final boolean closing;
        private final Map<String, String> attributes;

        private Tag(String name, boolean closing, Map<String, String> attributes) {
            this.name = name;
            this.closing = closing;
            this.attributes = attributes;
        }
    }

    private static final class TagReader {
        private final String html;
        private int position;

        private TagReader(String html) {
            this.html = html;
        }

        private Tag next() {
            while (position < html.length()) {
                int lt = html.indexOf('<', position);
                if (lt < 0) {
                    position = html.length();
                    return null;
                }
                if (html.startsWith("<!--", lt)) {
                    int end = html.indexOf("-->", lt + 4);
                    position = end < 0 ? html.length() : end + 3;
                    continue;
                }
                if (html.startsWith("<![CDATA[", lt)) {
                    int end = html.indexOf("]]>", lt + 9);
                    position = end < 0 ? html.length() : end + 3;
                    continue;
                }
                if (lt + 1 >= html.length()) {
                    position = html.length();
                    return null;
                }
                char nextChar = html.charAt(lt + 1);
                if (nextChar == '!' || nextChar == '?') {
                    int end = html.indexOf('>', lt + 2);
                    position = end < 0 ? html.length() : end + 1;
                    continue;
                }
                int i = lt + 1;
                boolean closing = false;
                if (html.charAt(i) == '/') {
                    closing = true;
                    i++;
                }
                while (i < html.length() && Character.isWhitespace(html.charAt(i))) {
                    i++;
                }
                int nameStart = i;
                while (i < html.length() && isTagNameChar(html.charAt(i))) {
                    i++;
                }
                if (i == nameStart) {
                    position = lt + 1;
                    continue;
                }
                String name = html.substring(nameStart, i).toLowerCase(Locale.ROOT);
                Map<String, String> attributes = new HashMap<>();
                boolean complete = false;
                while (i < html.length()) {
                    char c = html.charAt(i);
                    if (c == '>') {
                        i++;
                        complete = true;
                        break;
                    }
                    if (Character.isWhitespace(c) || c == '/') {
                        i++;
                        continue;
                    }
                    int attrStart = i;
                    while (i < html.length()) {
                        char ac = html.charAt(i);
                        if (Character.isWhitespace(ac) || ac == '=' || ac == '>' || ac == '/') {
                            break;
                        }
                        i++;
                    }
                    if (i == attrStart) {
                        i++;
                        continue;
                    }
                    String attrName = html.substring(attrStart, i).toLowerCase(Locale.ROOT);
                    while (i < html.length() && Character.isWhitespace(html.charAt(i))) {
                        i++;
                    }
                    String attrValue = "";
                    if (i < html.length() && html.charAt(i) == '=') {
                        i++;
                        while (i < html.length() && Character.isWhitespace(html.charAt(i))) {
                            i++;
                        }
                        if (i < html.length() && (html.charAt(i) == '"' || html.charAt(i) == '\'')) {
                            char quote = html.charAt(i++);
                            int valueStart = i;
                            while (i < html.length() && html.charAt(i) != quote) {
                                i++;
                            }
                            if (i >= html.length()) {
                                // Unterminated attribute: fail open for the rest of the document.
                                position = html.length();
                                return null;
                            }
                            attrValue = html.substring(valueStart, i);
                            i++;
                        } else {
                            int valueStart = i;
                            while (i < html.length() && !Character.isWhitespace(html.charAt(i))
                                    && html.charAt(i) != '>') {
                                i++;
                            }
                            attrValue = html.substring(valueStart, i);
                        }
                    }
                    attributes.put(attrName, attrValue);
                }
                if (!complete) {
                    position = html.length();
                    return null;
                }
                position = i;
                if (!closing && ("script".equals(name) || "style".equals(name))) {
                    skipRawTextElement(name);
                    continue;
                }
                return new Tag(name, closing, attributes);
            }
            return null;
        }

        private void skipRawTextElement(String name) {
            String closingPrefix = "</" + name;
            int from = position;
            while (from < html.length()) {
                int idx = indexOfIgnoreCase(closingPrefix, from);
                if (idx < 0) {
                    position = html.length();
                    return;
                }
                int after = idx + closingPrefix.length();
                if (after >= html.length()
                        || html.charAt(after) == '>'
                        || Character.isWhitespace(html.charAt(after))) {
                    int gt = html.indexOf('>', after);
                    position = gt < 0 ? html.length() : gt + 1;
                    return;
                }
                from = idx + 1;
            }
            position = html.length();
        }

        private int indexOfIgnoreCase(String needle, int fromIndex) {
            int max = html.length() - needle.length();
            for (int i = fromIndex; i <= max; i++) {
                if (html.regionMatches(true, i, needle, 0, needle.length())) {
                    return i;
                }
            }
            return -1;
        }

        private static boolean isTagNameChar(char c) {
            return Character.isLetterOrDigit(c) || c == '-' || c == ':' || c == '_';
        }
    }
}
