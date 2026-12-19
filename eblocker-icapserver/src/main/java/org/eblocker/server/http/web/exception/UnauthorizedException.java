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

public class UnauthorizedException extends ServiceException {
    private static final long serialVersionUID = -4052865315153249126L;

    public UnauthorizedException() {
        super(HttpResponseStatus.UNAUTHORIZED);
    }

    public UnauthorizedException(String message) {
        super(HttpResponseStatus.UNAUTHORIZED, message);
    }

    public UnauthorizedException(Throwable cause) {
        super(HttpResponseStatus.UNAUTHORIZED, cause);
    }

    public UnauthorizedException(String message, Throwable cause) {
        super(HttpResponseStatus.UNAUTHORIZED, message, cause);
    }
}
