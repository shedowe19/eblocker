/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.http.server;

import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.http.web.exception.MethodNotAllowedException;
import org.eblocker.server.http.web.exception.ServiceNotAvailableServiceException;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.eblocker.server.http.web.Postprocessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ExceptionLogger implements Postprocessor {
    private static final Logger log = LoggerFactory.getLogger(ExceptionLogger.class);
    private final FatalErrorHandler fatalErrorHandler;

    public ExceptionLogger() {
        this(FatalErrorHandler.noOp());
    }

    public ExceptionLogger(FatalErrorHandler fatalErrorHandler) {
        this.fatalErrorHandler = fatalErrorHandler != null ? fatalErrorHandler : FatalErrorHandler.noOp();
    }

    @Override
    public void process(Request request, Response response) {
        if (!response.hasException()) {
            return;
        }

        Throwable e = response.getException();
        if (e instanceof Error) {
            String url = request != null ? request.getUrl() : "<unknown>";
            log.error("Fatal error during HTTP request {}", url, e);
            fatalErrorHandler.onFatalError("HTTP pipeline " + url, e);
            return;
        }
        if (isExpectedException(request, response, e)) {
            return;
        }

        if (log.isDebugEnabled()) {
            // Log stack trace only in debug mode
            log.error(getLogMessage(request, response, e), e);
        } else {
            // Log as error, but w/o stack trace
            log.error(getLogMessage(request, response, e));
        }
    }

    boolean isExpectedException(Request request, Response response, Throwable e) {
        // OPTIONS requests for routes without an OPTIONS handler are expected to fail with 405
        if (e instanceof MethodNotAllowedException && HttpMethod.OPTIONS.equals(request.getHttpMethod())) {
            if (log.isDebugEnabled()) {
                log.debug(getLogMessage(request, response, e));
            }
            return true;
        }

        // Do not log Unauthorized exceptions by default, as they are expected and quite frequent
        if (e instanceof UnauthorizedException) {
            String error = e.getMessage();
            if (error != null && (error.startsWith("error.token.") || error.startsWith("error.credentials."))) {
                if (log.isDebugEnabled()) {
                    log.debug(getLogMessage(request, response, e));
                }
                return true;
            }
        }

        // Do not log ServiceNotAvailable exceptions by default, as they are expected and may be frequent during restart
        if (e instanceof ServiceNotAvailableServiceException) {
            if (log.isDebugEnabled()) {
                log.debug(getLogMessage(request, response, e));
            }
            return true;
        }

        return false;
    }

    private String getLogMessage(Request request, Response response, Throwable e) {
        return "Returning " +
                response.getResponseStatus().code() + " " +
                response.getResponseStatus().reasonPhrase() + " for " +
                request.getHttpMethod().name() + " " +
                request.getUrl() + " caused by " +
                e.getClass().getName() + ": " + e.getMessage();
    }
}
