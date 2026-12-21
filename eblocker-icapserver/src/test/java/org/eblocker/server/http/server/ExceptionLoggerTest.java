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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.server;

import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.http.web.exception.MethodNotAllowedException;
import org.eblocker.server.http.web.exception.ServiceNotAvailableServiceException;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ExceptionLoggerTest {

    private final ExceptionLogger exceptionLogger = new ExceptionLogger();

    @Test
    public void optionsMethodNotAllowedIsExpectedAndResponseIsKept() {
        Request request = createRequest(HttpMethod.OPTIONS);
        MethodNotAllowedException exception = new MethodNotAllowedException("no options route", List.of(HttpMethod.GET));
        Response response = new Response();
        response.setResponseStatus(HttpResponseStatus.METHOD_NOT_ALLOWED);
        response.setException(exception);

        assertTrue(exceptionLogger.isExpectedException(request, response, exception));

        exceptionLogger.process(request, response);

        assertSame(exception, response.getException());
        assertSame(HttpResponseStatus.METHOD_NOT_ALLOWED, response.getResponseStatus());
        assertTrue(response.hasException());
    }

    @Test
    public void nonOptionsMethodNotAllowedIsNotExpected() {
        MethodNotAllowedException exception = new MethodNotAllowedException("method not allowed", List.of(HttpMethod.GET));
        Response response = new Response();
        response.setResponseStatus(HttpResponseStatus.METHOD_NOT_ALLOWED);
        response.setException(exception);

        assertFalse(exceptionLogger.isExpectedException(createRequest(HttpMethod.GET), response, exception));
        assertFalse(exceptionLogger.isExpectedException(createRequest(HttpMethod.POST), response, exception));
    }

    @Test
    public void otherExceptionOnOptionsIsNotExpected() {
        IllegalStateException exception = new IllegalStateException("unexpected");
        Response response = new Response();
        response.setResponseStatus(HttpResponseStatus.INTERNAL_SERVER_ERROR);
        response.setException(exception);

        assertFalse(exceptionLogger.isExpectedException(createRequest(HttpMethod.OPTIONS), response, exception));
    }

    @Test
    public void existingExpectedExceptionsRemainExpected() {
        Request request = createRequest(HttpMethod.GET);
        Response response = new Response();

        UnauthorizedException unauthorized = new UnauthorizedException("error.token.invalid");
        response.setResponseStatus(HttpResponseStatus.UNAUTHORIZED);
        response.setException(unauthorized);
        assertTrue(exceptionLogger.isExpectedException(request, response, unauthorized));

        ServiceNotAvailableServiceException unavailable = new ServiceNotAvailableServiceException("restarting");
        response.setResponseStatus(HttpResponseStatus.SERVICE_UNAVAILABLE);
        response.setException(unavailable);
        assertTrue(exceptionLogger.isExpectedException(request, response, unavailable));
    }

    @Test
    public void errorsAreEscalatedToFatalErrorHandler() {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        ExceptionLogger logger = new ExceptionLogger(fatalErrorHandler);
        Request request = createRequest(HttpMethod.GET);
        Response response = new Response();
        OutOfMemoryError error = new OutOfMemoryError("simulated");
        response.setResponseStatus(HttpResponseStatus.INTERNAL_SERVER_ERROR);
        response.setException(error);

        logger.process(request, response);

        Mockito.verify(fatalErrorHandler).onFatalError("HTTP pipeline " + request.getUrl(), error);
    }

    @Test
    public void errorWithMissingRequestUsesUnknownUrl() {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        ExceptionLogger logger = new ExceptionLogger(fatalErrorHandler);
        Response response = new Response();
        AssertionError error = new AssertionError("simulated");
        response.setResponseStatus(HttpResponseStatus.INTERNAL_SERVER_ERROR);
        response.setException(error);

        logger.process(null, response);

        Mockito.verify(fatalErrorHandler).onFatalError("HTTP pipeline <unknown>", error);
    }

    @Test
    public void defaultExceptionLoggerHandlesErrorsWithoutThrowing() {
        ExceptionLogger logger = new ExceptionLogger();
        Response response = new Response();
        response.setResponseStatus(HttpResponseStatus.INTERNAL_SERVER_ERROR);
        response.setException(new AssertionError("simulated"));

        logger.process(createRequest(HttpMethod.GET), response);
    }

    private Request createRequest(HttpMethod method) {
        return new Request(new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, method, "/api/test"), null);
    }
}
