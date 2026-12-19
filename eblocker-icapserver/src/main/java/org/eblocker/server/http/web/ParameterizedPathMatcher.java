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
package org.eblocker.server.http.web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ParameterizedPathMatcher implements PathMatcher {
    private static final String URL_PARAM_REGEX = "\\{(\\w*?)\\}";
    private static final Pattern URL_PARAM_PATTERN = Pattern.compile(URL_PARAM_REGEX);
    private static final String URL_FORMAT_REGEX = "(?:\\.\\{format\\})$";
    private static final String URL_PARAM_MATCH_REGEX = "([^/?#]+?)";
    private static final String URL_QUERY_STRING_REGEX = "(?:\\?.*?)?$";

    private final String urlPattern;
    private final List<String> parameterNames = new ArrayList<>();
    private final Pattern compiledUrl;

    ParameterizedPathMatcher(String pattern) {
        String normalized = pattern;
        if (normalized == null) {
            normalized = "/";
        } else if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        this.urlPattern = normalized;
        acquireParameterNames();
        String parsedPattern = normalized.replaceFirst(URL_FORMAT_REGEX, "(?:\\.([\\w%]+?))?");
        parsedPattern = parsedPattern.replaceAll(URL_PARAM_REGEX, URL_PARAM_MATCH_REGEX);
        this.compiledUrl = Pattern.compile(parsedPattern + URL_QUERY_STRING_REGEX);
    }

    private void acquireParameterNames() {
        Matcher matcher = URL_PARAM_PATTERN.matcher(urlPattern);
        while (matcher.find()) {
            parameterNames.add(matcher.group(1));
        }
    }

    @Override
    public String getPattern() {
        return urlPattern.replaceFirst(URL_FORMAT_REGEX, "");
    }

    @Override
    public List<String> getParameterNames() {
        return Collections.unmodifiableList(parameterNames);
    }

    @Override
    public boolean matches(String url) {
        return match(url) != null;
    }

    @Override
    public UrlMatch match(String url) {
        if (url == null) {
            return null;
        }
        Matcher matcher = compiledUrl.matcher(url);
        if (!matcher.matches()) {
            return null;
        }
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < matcher.groupCount() && i < parameterNames.size(); i++) {
            String value = matcher.group(i + 1);
            if (value != null) {
                values.put(parameterNames.get(i), value);
            }
        }
        return new UrlMatch(values);
    }
}
