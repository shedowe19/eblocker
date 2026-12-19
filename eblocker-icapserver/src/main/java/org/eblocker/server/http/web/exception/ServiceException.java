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

import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.http.web.Response;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ServiceException extends RuntimeException {
    private static final long serialVersionUID = 1810995969641082808L;
    private static final HttpResponseStatus STATUS = HttpResponseStatus.INTERNAL_SERVER_ERROR;

    private final UUID id;
    private final HttpResponseStatus httpStatus;
    private Map<String, String> headers;

    public ServiceException() {
        this((String) null);
    }

    public ServiceException(HttpResponseStatus status) {
        this(status, (String) null);
    }

    public ServiceException(String message) {
        this(STATUS, message);
    }

    public ServiceException(HttpResponseStatus status, String message) {
        super(message);
        this.httpStatus = status;
        this.id = UUID.randomUUID();
    }

    public ServiceException(Throwable cause) {
        this(STATUS, cause);
    }

    public ServiceException(HttpResponseStatus status, Throwable cause) {
        super(cause);
        this.httpStatus = status;
        this.id = UUID.randomUUID();
    }

    public ServiceException(String message, Throwable cause) {
        this(STATUS, message, cause);
    }

    public ServiceException(HttpResponseStatus status, String message, Throwable cause) {
        super(message, cause);
        this.httpStatus = status;
        this.id = UUID.randomUUID();
    }

    public HttpResponseStatus getHttpStatus() {
        return httpStatus;
    }

    public UUID getId() {
        return id;
    }

    @Override
    public String toString() {
        return String.format("%s (%s): %s, %s",
                getClass().getSimpleName(),
                getId().toString(),
                getHttpStatus().toString(),
                getLocalizedMessage());
    }

    public void augmentResponse(Response response) {
        if (hasHeaders()) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                response.addHeader(header.getKey(), header.getValue());
            }
        }
    }

    public void setHeader(String name, String value) {
        if (headers == null) {
            headers = new HashMap<>();
        }
        headers.put(name, value);
    }

    public boolean hasHeaders() {
        return headers != null && !headers.isEmpty();
    }

    public String getHeader(String name) {
        return headers == null ? null : headers.get(name);
    }

    public static boolean isAssignableFrom(Throwable exception) {
        return ServiceException.class.isAssignableFrom(exception.getClass());
    }
}
