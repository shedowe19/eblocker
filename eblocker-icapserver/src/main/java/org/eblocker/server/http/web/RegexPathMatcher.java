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

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RegexPathMatcher implements PathMatcher {
    static final String PARAMETER_PREFIX = "regexGroup";

    private final Pattern pattern;

    RegexPathMatcher(String regex) {
        this(Pattern.compile(regex));
    }

    RegexPathMatcher(Pattern pattern) {
        this.pattern = pattern;
    }

    @Override
    public String getPattern() {
        return pattern.pattern();
    }

    @Override
    public List<String> getParameterNames() {
        return Collections.emptyList();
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
        Matcher matcher = pattern.matcher(url);
        if (!matcher.matches()) {
            return null;
        }
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < matcher.groupCount(); i++) {
            String value = matcher.group(i + 1);
            if (value != null) {
                values.put(PARAMETER_PREFIX + i, value);
            }
        }
        return new UrlMatch(values);
    }
}
