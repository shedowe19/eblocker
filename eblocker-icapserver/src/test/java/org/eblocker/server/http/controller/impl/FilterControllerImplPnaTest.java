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

import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.page.PageContextStore;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

class FilterControllerImplPnaTest {

    @Test
    void badgeResponseAllowsChromePrivateNetworkAccess() throws Exception {
        SessionStore sessionStore = Mockito.mock(SessionStore.class);
        PageContextStore pageContextStore = Mockito.mock(PageContextStore.class);
        PageContext pageContext = Mockito.mock(PageContext.class);
        when(pageContext.getBlockedAds()).thenReturn(2);
        when(pageContext.getBlockedTrackings()).thenReturn(3);
        Request request = Mockito.mock(Request.class);
        when(request.getHeader("pageContextId")).thenReturn("context-id");
        when(pageContextStore.get("context-id")).thenReturn(pageContext);
        Response response = new Response();
        FilterControllerImpl controller = new FilterControllerImpl(sessionStore, pageContextStore);

        Object result = controller.getBadge(request, response);

        assertEquals("true", response.getHeader("Access-Control-Allow-Private-Network"));
        assertEquals("*", response.getHeader("Access-Control-Allow-Origin"));
        assertEquals(Map.of("badge", 5), result);
    }
}
