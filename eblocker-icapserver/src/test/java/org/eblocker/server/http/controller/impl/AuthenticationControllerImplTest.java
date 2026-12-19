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
package org.eblocker.server.http.controller.impl;

import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.common.page.PageContextStore;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.http.security.Credentials;
import org.eblocker.server.http.security.PasswordResetToken;
import org.eblocker.server.http.security.SecurityService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class AuthenticationControllerImplTest {
    private SecurityService securityService;
    private SessionStore sessionStore;
    private PageContextStore pageContextStore;
    private AuthenticationControllerImpl controller;
    private Request request;
    private Response response;
    private final IpAddress unknownIp = IpAddress.parse("192.0.2.77");

    @BeforeEach
    void setUp() {
        securityService = Mockito.mock(SecurityService.class);
        sessionStore = Mockito.mock(SessionStore.class);
        pageContextStore = Mockito.mock(PageContextStore.class);
        controller = new AuthenticationControllerImpl(securityService, sessionStore, pageContextStore);
        request = Mockito.mock(Request.class);
        response = Mockito.mock(Response.class);
        Mockito.when(sessionStore.getSession(Mockito.any()))
                .thenThrow(new EblockerException("Can not retrieve a session for an unknown device"));
    }

    @Test
    void enableUsesRequestIpWithoutSession() {
        Credentials credentials = new Credentials("old", "new");
        ControllerTestUtils.setIpAddressOfMockRequest(unknownIp, request);
        Mockito.when(request.getBodyAs(Credentials.class)).thenReturn(credentials);

        assertDoesNotThrow(() -> controller.enable(request, response));

        verify(securityService).setPassword(credentials, unknownIp);
        verify(sessionStore, never()).getSession(Mockito.any());
    }

    @Test
    void disableUsesRequestIpWithoutSession() {
        Credentials credentials = new Credentials("old", null);
        ControllerTestUtils.setIpAddressOfMockRequest(unknownIp, request);
        Mockito.when(request.getBodyAs(Credentials.class)).thenReturn(credentials);

        assertDoesNotThrow(() -> controller.disable(request, response));

        verify(securityService).removePassword(credentials, unknownIp);
        verify(sessionStore, never()).getSession(Mockito.any());
    }

    @Test
    void executeResetUsesRequestIpWithoutSession() {
        PasswordResetToken token = new PasswordResetToken("token", null, 300L, false);
        ControllerTestUtils.setIpAddressOfMockRequest(unknownIp, request);
        Mockito.when(request.getBodyAs(PasswordResetToken.class)).thenReturn(token);

        assertDoesNotThrow(() -> controller.executeReset(request, response));

        verify(securityService).executeReset(token, unknownIp);
        verify(sessionStore, never()).getSession(Mockito.any());
    }

    @Test
    void enableDisableResetWithoutTransactionIpPassNullToService() {
        Credentials credentials = new Credentials("old", "new");
        PasswordResetToken token = new PasswordResetToken("token", null, 300L, false);
        Mockito.when(request.getBodyAs(Credentials.class)).thenReturn(credentials);
        Mockito.when(request.getBodyAs(PasswordResetToken.class)).thenReturn(token);

        assertDoesNotThrow(() -> controller.enable(request, response));
        assertDoesNotThrow(() -> controller.disable(request, response));
        assertDoesNotThrow(() -> controller.executeReset(request, response));

        verify(securityService).setPassword(credentials, null);
        verify(securityService).removePassword(credentials, null);
        verify(securityService).executeReset(token, null);
        verify(sessionStore, never()).getSession(Mockito.any());
    }
}
