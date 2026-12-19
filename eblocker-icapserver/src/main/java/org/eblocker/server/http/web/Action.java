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

import java.util.Collection;
import java.util.Map;

public class Action {
    private final Route route;
    private final UrlMatch match;

    public Action(Route route, UrlMatch match) {
        this.route = route;
        this.match = match;
    }

    public Route getRoute() {
        return route;
    }

    public boolean shouldSerializeResponse() {
        return route.shouldSerializeResponse();
    }

    public Object invoke(Request request, Response response) {
        return route.invoke(request, response);
    }

    public Collection<Map.Entry<String, String>> getParameters() {
        return match.parameterSet();
    }

    public String getParameter(String key) {
        return match.get(key);
    }
}
