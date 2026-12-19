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
package org.eblocker.server.http.controller.impl;

import org.eblocker.server.app.DeviceProperties;
import org.eblocker.server.common.data.SetupWizardInfo;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.common.registration.RegistrationState;
import org.eblocker.server.http.service.RegistrationServiceAvailabilityCheck;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SetupWizardControllerImplTest {

    @Test
    public void testLocalModeDoesNotRequireCloudRegistrationSetup() {
        DeviceProperties deviceProperties = Mockito.mock(DeviceProperties.class);
        DeviceRegistrationProperties registrationProperties = Mockito.mock(DeviceRegistrationProperties.class);
        RegistrationServiceAvailabilityCheck availabilityCheck = Mockito.mock(RegistrationServiceAvailabilityCheck.class);
        Mockito.when(registrationProperties.isLocalMode()).thenReturn(true);
        Mockito.when(registrationProperties.getRegistrationState()).thenReturn(RegistrationState.OK_UNREGISTERED);

        SetupWizardControllerImpl controller = new SetupWizardControllerImpl(deviceProperties, registrationProperties, availabilityCheck);
        SetupWizardInfo info = controller.getInfo(Mockito.mock(Request.class), Mockito.mock(Response.class));

        assertFalse(info.isSetupRequired());
        assertTrue(info.isLocalMode());
        assertTrue(controller.didUserFinishSetupWizard(Mockito.mock(Request.class), Mockito.mock(Response.class)));
        Mockito.verifyNoInteractions(availabilityCheck);
    }
}
