/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.eblocker.server.http.controller.impl;

import org.eblocker.server.common.blocker.Blocker;
import org.eblocker.server.common.blocker.BlockerService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.icap.filter.content.ContentFilterManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BlockerControllerImplTest {

    private BlockerService blockerService;
    private ContentFilterManager contentFilterManager;
    private BlockerControllerImpl controller;
    private Request request;
    private Response response;

    @BeforeEach
    void setUp() {
        blockerService = Mockito.mock(BlockerService.class);
        contentFilterManager = Mockito.mock(ContentFilterManager.class);
        controller = new BlockerControllerImpl(blockerService, contentFilterManager);
        request = Mockito.mock(Request.class);
        response = new Response();
    }

    @Test
    void createBlockerRejectsMissingPayload() {
        when(request.getBodyAs(Blocker.class)).thenReturn(null);

        assertThrows(BadRequestException.class, () -> controller.createBlocker(request, response));
        verifyNoInteractions(blockerService);
    }

    @Test
    void updateBlockerRejectsMissingPayload() {
        when(request.getBodyAs(Blocker.class)).thenReturn(null);

        assertThrows(BadRequestException.class, () -> controller.updateBlocker(request, response));
        verifyNoInteractions(blockerService);
    }

    @Test
    void createBlockerDelegatesValidPayload() {
        Blocker blocker = Mockito.mock(Blocker.class);
        when(request.getBodyAs(Blocker.class)).thenReturn(blocker);
        when(blockerService.createBlocker(blocker)).thenReturn(blocker);

        assertSame(blocker, controller.createBlocker(request, response));
        verify(blockerService).createBlocker(blocker);
    }

    @Test
    void removeBlockerRejectsMissingId() {
        when(request.getHeader("id")).thenReturn(null);

        assertThrows(BadRequestException.class, () -> controller.removeBlocker(request, response));
        verifyNoInteractions(blockerService);
    }

    @Test
    void removeBlockerRejectsInvalidId() {
        when(request.getHeader("id")).thenReturn("not-a-number");

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.removeBlocker(request, response));

        assertTrue(exception.getCause() instanceof NumberFormatException);
        verifyNoInteractions(blockerService);
    }

    @Test
    void removeBlockerDeletesValidId() {
        when(request.getHeader("id")).thenReturn("42");

        controller.removeBlocker(request, response);

        verify(blockerService).deleteBlocker(42);
    }

    @Test
    void getBlockersRejectsInvalidEnumFilter() {
        when(request.getHeader("type")).thenReturn("not-a-blocker-type");

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.getBlockers(request, response));

        assertTrue(exception.getCause() instanceof IllegalArgumentException);
        verifyNoInteractions(blockerService);
    }

    @Test
    void getBlockersWithoutFiltersReturnsAll() {
        when(blockerService.getBlockers(true)).thenReturn(Collections.emptyList());

        assertTrue(controller.getBlockers(request, response).isEmpty());
        verify(blockerService).getBlockers(true);
    }

    @Test
    void getBlockersCanOmitListContent() {
        when(request.getHeader("includeContent")).thenReturn("false");
        when(blockerService.getBlockers(false)).thenReturn(Collections.emptyList());

        assertTrue(controller.getBlockers(request, response).isEmpty());
        verify(blockerService).getBlockers(false);
    }

    @Test
    void getElementHidingRulesMapsCorruptFileToBadRequest() throws IOException {
        when(contentFilterManager.getCustomRules())
                .thenThrow(new IllegalArgumentException("Expected domain##selector"));

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.getElementHidingRules(request, response));

        assertTrue(exception.getMessage().contains("Expected domain##selector"));
    }
}
