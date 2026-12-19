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

import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.http.web.exception.ServiceException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable relationship between a URL pattern and a controller method.
 */
public class Route {
    private final PathMatcher urlMatcher;
    private final Object controller;
    private final Method action;
    private final HttpMethod method;
    private final boolean shouldSerializeResponse;
    private final String name;
    private final Set<String> flags;
    private final Map<String, Object> parameters;
    private final String baseUrl;

    Route(PathMatcher urlMatcher, Object controller, Method action, HttpMethod method,
          boolean shouldSerializeResponse, String name, Set<String> flags,
          Map<String, Object> parameters, String baseUrl) {
        this.urlMatcher = urlMatcher;
        this.controller = controller;
        this.action = action;
        this.method = method;
        this.shouldSerializeResponse = shouldSerializeResponse;
        this.name = name;
        this.flags = flags == null ? Collections.emptySet() : new HashSet<>(flags);
        this.parameters = parameters == null ? Collections.emptyMap() : new HashMap<>(parameters);
        this.baseUrl = baseUrl;
        try {
            this.action.trySetAccessible();
        } catch (RuntimeException ignored) {
            // public methods on public types can still be invoked
        }
    }

    public boolean isFlagged(String flag) {
        if (flag == null) {
            return false;
        }
        return flags.contains(flag);
    }

    public boolean containsAllFlags(String[] flagValues) {
        if (flagValues == null) {
            return false;
        }
        return flags.containsAll(Arrays.asList(flagValues));
    }

    public boolean containsAnyFlags(String[] flagValues) {
        if (flagValues == null) {
            return false;
        }
        for (String flag : flagValues) {
            if (isFlagged(flag)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasParameter(String parameterName) {
        return getParameter(parameterName) != null;
    }

    public Object getParameter(String parameterName) {
        return parameters.get(parameterName);
    }

    public Method getAction() {
        return action;
    }

    public Object getController() {
        return controller;
    }

    public HttpMethod getMethod() {
        return method;
    }

    public String getName() {
        return name;
    }

    public boolean hasName() {
        return name != null && !name.trim().isEmpty();
    }

    public String getBaseUrl() {
        return baseUrl == null ? "" : baseUrl;
    }

    public String getFullPattern() {
        return getBaseUrl() + getPattern();
    }

    public String getPattern() {
        return urlMatcher.getPattern();
    }

    public boolean shouldSerializeResponse() {
        return shouldSerializeResponse;
    }

    public UrlMatch match(String url) {
        return urlMatcher.match(url);
    }

    public List<String> getUrlParameters() {
        return urlMatcher.getParameterNames();
    }

    public Object invoke(Request request, Response response) {
        try {
            return action.invoke(controller, request, response);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new RuntimeException(cause);
        } catch (Exception e) {
            throw new ServiceException(e);
        }
    }
}
