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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class RouteMapping {
    private final Map<HttpMethod, List<Route>> routes = new HashMap<>();
    private final List<Route> deleteRoutes = new ArrayList<>();
    private final List<Route> getRoutes = new ArrayList<>();
    private final List<Route> postRoutes = new ArrayList<>();
    private final List<Route> putRoutes = new ArrayList<>();
    private final List<Route> optionRoutes = new ArrayList<>();
    private final List<Route> headRoutes = new ArrayList<>();
    private final List<Route> patchRoutes = new ArrayList<>();

    private final Map<String, Map<HttpMethod, Route>> routesByName = new HashMap<>();
    private final Map<String, List<Route>> routesByPattern = new LinkedHashMap<>();

    public RouteMapping() {
        routes.put(HttpMethod.DELETE, deleteRoutes);
        routes.put(HttpMethod.GET, getRoutes);
        routes.put(HttpMethod.POST, postRoutes);
        routes.put(HttpMethod.PUT, putRoutes);
        routes.put(HttpMethod.HEAD, headRoutes);
        routes.put(HttpMethod.OPTIONS, optionRoutes);
        routes.put(HttpMethod.PATCH, patchRoutes);
    }

    public List<Route> getRoutesFor(HttpMethod method) {
        List<Route> routesFor = routes.get(method);
        if (routesFor == null) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(routesFor);
    }

    public Action getActionFor(HttpMethod method, String path) {
        List<Route> methodRoutes = routes.get(method);
        if (methodRoutes == null) {
            return null;
        }
        for (Route route : methodRoutes) {
            UrlMatch match = route.match(path);
            if (match != null) {
                return new Action(route, match);
            }
        }
        return null;
    }

    public List<Route> getMatchingRoutes(String path) {
        for (List<Route> patternRoutes : routesByPattern.values()) {
            if (!patternRoutes.isEmpty() && patternRoutes.get(0).match(path) != null) {
                return Collections.unmodifiableList(patternRoutes);
            }
        }
        return Collections.emptyList();
    }

    public List<HttpMethod> getAllowedMethods(String path) {
        List<Route> matchingRoutes = getMatchingRoutes(path);
        if (matchingRoutes.isEmpty()) {
            return Collections.emptyList();
        }
        List<HttpMethod> methods = new ArrayList<>();
        for (Route route : matchingRoutes) {
            methods.add(route.getMethod());
        }
        return methods;
    }

    public Route getNamedRoute(String name, HttpMethod method) {
        Map<HttpMethod, Route> routesByMethod = routesByName.get(name);
        if (routesByMethod == null) {
            return null;
        }
        return routesByMethod.get(method);
    }

    public void addRoute(Route route) {
        List<Route> list = routes.get(route.getMethod());
        if (list == null) {
            list = new ArrayList<>();
            routes.put(route.getMethod(), list);
        }
        list.add(route);
        routesByPattern.computeIfAbsent(route.getPattern(), key -> new ArrayList<>()).add(route);
        if (route.hasName()) {
            routesByName.computeIfAbsent(route.getName(), key -> new HashMap<>()).put(route.getMethod(), route);
        }
    }
}
