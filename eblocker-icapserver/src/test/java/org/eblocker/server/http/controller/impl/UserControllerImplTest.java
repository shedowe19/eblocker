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
package org.eblocker.server.http.controller.impl;

import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.UserModuleTransport;
import org.eblocker.server.common.data.UserRole;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class UserControllerImplTest {

    private UserControllerImpl controller;
    private Request request;
    private Response response;

    @BeforeEach
    void setUp() {
        UserService userService = Mockito.mock(UserService.class);
        UserModule user = Mockito.mock(UserModule.class);
        Mockito.when(user.getId()).thenReturn(3);
        Mockito.when(user.getAssociatedProfileId()).thenReturn(4);
        Mockito.when(user.getName()).thenReturn("Alice");
        Mockito.when(user.getNameKey()).thenReturn(null);
        Mockito.when(user.getBirthday()).thenReturn(LocalDate.of(2012, 3, 4));
        Mockito.when(user.getUserRole()).thenReturn(UserRole.CHILD);
        Mockito.when(user.isSystem()).thenReturn(false);
        Mockito.when(user.getPin()).thenReturn(null);
        Mockito.when(userService.getUsers(false)).thenReturn(List.of(user));
        controller = new UserControllerImpl(userService);
        request = Mockito.mock(Request.class);
        response = new Response();
    }

    @Test
    void dashboardUsersHideBirthdayButKeepRequiredMetadata() {
        Mockito.when(request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT)).thenReturn(AppContext.DASHBOARD);

        Collection<UserModuleTransport> users = controller.getUsers(request, response);

        assertEquals(1, users.size());
        UserModuleTransport user = users.iterator().next();
        assertEquals(3, user.getId());
        assertEquals(4, user.getAssociatedProfileId());
        assertEquals("Alice", user.getName());
        assertEquals(UserRole.CHILD, user.getUserRole());
        assertNull(user.getBirthday());
    }

    @Test
    void adminConsoleUsersKeepBirthday() {
        Mockito.when(request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT)).thenReturn(AppContext.ADMINCONSOLE);

        Collection<UserModuleTransport> users = controller.getUsers(request, response);

        assertEquals(1, users.size());
        assertEquals(LocalDate.of(2012, 3, 4), users.iterator().next().getBirthday());
    }

    @Test
    void missingAppContextKeepsResponseCompatibility() {
        Collection<UserModuleTransport> users = controller.getUsers(request, response);

        assertEquals(1, users.size());
        assertEquals(LocalDate.of(2012, 3, 4), users.iterator().next().getBirthday());
    }
}
