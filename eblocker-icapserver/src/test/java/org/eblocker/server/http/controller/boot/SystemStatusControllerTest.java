/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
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
package org.eblocker.server.http.controller.boot;

import org.eblocker.server.common.data.systemstatus.SystemParameters;
import org.eblocker.server.http.service.ShutdownService;
import org.eblocker.server.http.service.SystemParametersService;
import org.eblocker.server.http.service.SystemStatusService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.when;

class SystemStatusControllerTest {

    @Test
    void getSystemParametersDelegatesToService() {
        SystemStatusService statusService = Mockito.mock(SystemStatusService.class);
        ShutdownService shutdownService = Mockito.mock(ShutdownService.class);
        SystemParametersService parametersService = Mockito.mock(SystemParametersService.class);
        SystemParameters expected = Mockito.mock(SystemParameters.class);
        when(parametersService.getSystemParameters()).thenReturn(expected);
        SystemStatusController controller = new SystemStatusController(statusService, shutdownService, parametersService);

        assertSame(expected, controller.getSystemParameters(Mockito.mock(Request.class), new Response()));
    }
}
