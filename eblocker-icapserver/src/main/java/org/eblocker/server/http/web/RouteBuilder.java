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

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class RouteBuilder {
    private static final List<HttpMethod> DEFAULT_HTTP_METHODS = Arrays.asList(
            HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE);
    private static final Map<HttpMethod, String> DEFAULT_ACTION_NAMES = new HashMap<>();

    static {
        DEFAULT_ACTION_NAMES.put(HttpMethod.DELETE, "delete");
        DEFAULT_ACTION_NAMES.put(HttpMethod.GET, "read");
        DEFAULT_ACTION_NAMES.put(HttpMethod.POST, "create");
        DEFAULT_ACTION_NAMES.put(HttpMethod.PUT, "update");
    }

    private final String uri;
    private final Object controller;
    private final boolean regex;
    private final List<HttpMethod> methods = new ArrayList<>();
    private final Map<HttpMethod, String> actionNames = new HashMap<>();
    private final Set<String> flags = new HashSet<>();
    private final Map<String, Object> parameters = new HashMap<>();
    private boolean shouldSerializeResponse = true;
    private String name;
    private String baseUrl;
    private String defaultFormat;
    private final List<String> supportedFormats = new ArrayList<>();

    RouteBuilder(String uri, Object controller, boolean regex) {
        this.uri = uri;
        this.controller = controller;
        this.regex = regex;
    }

    public RouteBuilder action(String action, HttpMethod method) {
        actionNames.putIfAbsent(method, action);
        if (!methods.contains(method)) {
            methods.add(method);
        }
        return this;
    }

    public RouteBuilder baseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
        return this;
    }

    public RouteBuilder method(HttpMethod... newMethods) {
        for (HttpMethod method : newMethods) {
            if (!methods.contains(method)) {
                methods.add(method);
            }
        }
        return this;
    }

    public RouteBuilder noSerialization() {
        shouldSerializeResponse = false;
        return this;
    }

    public RouteBuilder performSerialization() {
        shouldSerializeResponse = true;
        return this;
    }

    public RouteBuilder name(String name) {
        this.name = name;
        return this;
    }

    public RouteBuilder format(String format) {
        if (!supportedFormats.contains(format)) {
            supportedFormats.add(format);
        }
        return this;
    }

    public RouteBuilder defaultFormat(String format) {
        this.defaultFormat = format;
        return this;
    }

    public RouteBuilder flag(String flagValue) {
        flags.add(flagValue);
        return this;
    }

    public RouteBuilder parameter(String parameterName, Object value) {
        parameters.put(parameterName, value);
        return this;
    }

    public RouteBuilder useStreamingMultipartUpload() {
        return this;
    }

    public RouteBuilder useStreamingDownload() {
        return this;
    }

    List<Route> build(String defaultBaseUrl) {
        List<HttpMethod> methodsToBuild = methods.isEmpty() ? DEFAULT_HTTP_METHODS : methods;
        PathMatcher matcher = regex ? new RegexPathMatcher(uri) : new ParameterizedPathMatcher(uri);
        String effectiveBaseUrl = baseUrl != null ? baseUrl : defaultBaseUrl;
        List<Route> routes = new ArrayList<>();
        for (HttpMethod method : methodsToBuild) {
            String actionName = actionNames.get(method);
            if (actionName == null) {
                actionName = DEFAULT_ACTION_NAMES.get(method);
            }
            if (actionName == null) {
                actionName = method.name().toLowerCase();
            }
            Method action = determineActionMethod(controller, actionName);
            routes.add(new Route(matcher, controller, action, method, shouldSerializeResponse,
                    name, flags, parameters, effectiveBaseUrl));
        }
        return routes;
    }

    private Method determineActionMethod(Object controller, String actionName) {
        try {
            return controller.getClass().getMethod(actionName, Request.class, Response.class);
        } catch (Exception e) {
            throw new IllegalStateException("Could not resolve action '" + actionName + "' on "
                    + controller.getClass().getName(), e);
        }
    }
}
