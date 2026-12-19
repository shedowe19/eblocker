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
package org.eblocker.server.http.web.exception;

import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.http.web.Response;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

public class MethodNotAllowedException extends ServiceException {
    private static final long serialVersionUID = 4116758162425337982L;

    private List<HttpMethod> allowedMethods;

    public MethodNotAllowedException(List<HttpMethod> allowed) {
        super(HttpResponseStatus.METHOD_NOT_ALLOWED);
        setAllowedMethods(allowed);
    }

    public MethodNotAllowedException(String message, List<HttpMethod> allowed) {
        super(HttpResponseStatus.METHOD_NOT_ALLOWED, message);
        setAllowedMethods(allowed);
    }

    public MethodNotAllowedException(Throwable cause, List<HttpMethod> allowed) {
        super(HttpResponseStatus.METHOD_NOT_ALLOWED, cause);
        setAllowedMethods(allowed);
    }

    public MethodNotAllowedException(String message, Throwable cause, List<HttpMethod> allowed) {
        super(HttpResponseStatus.METHOD_NOT_ALLOWED, message, cause);
        setAllowedMethods(allowed);
    }

    public void setAllowedMethods(List<HttpMethod> allowed) {
        this.allowedMethods = Collections.unmodifiableList(allowed);
    }

    public List<HttpMethod> getAllowedMethods() {
        return allowedMethods;
    }

    @Override
    public void augmentResponse(Response response) {
        response.addHeader("Allow", getAllowedMethods().stream()
                .map(HttpMethod::name)
                .collect(Collectors.joining(",")));
    }
}
