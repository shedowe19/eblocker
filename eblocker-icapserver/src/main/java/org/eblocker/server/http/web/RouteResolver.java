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
import org.eblocker.server.http.web.exception.MethodNotAllowedException;
import org.eblocker.server.http.web.exception.NotFoundException;

import java.util.List;

public class RouteResolver {
    private final RouteMapping routeMapping;

    public RouteResolver(RouteMapping routes) {
        this.routeMapping = routes;
    }

    public Route getNamedRoute(String name, HttpMethod method) {
        return routeMapping.getNamedRoute(name, method);
    }

    public Action resolve(Request request) {
        Action action = routeMapping.getActionFor(request.getEffectiveHttpMethod(), request.getPath());
        if (action != null) {
            return action;
        }
        List<HttpMethod> allowedMethods = routeMapping.getAllowedMethods(request.getPath());
        if (allowedMethods != null && !allowedMethods.isEmpty()) {
            throw new MethodNotAllowedException(request.getUrl(), allowedMethods);
        }
        throw new NotFoundException("Unresolvable URL: " + request.getUrl());
    }
}
