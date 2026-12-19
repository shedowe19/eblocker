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
package org.eblocker.server.http.service;

import org.eblocker.registration.TosContainer;
import org.eblocker.registration.UpgradeInfo;
import org.eblocker.server.common.data.events.EventLogger;
import org.eblocker.server.common.registration.DeviceRegistrationClient;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class RegistrationServiceTest {

    private DeviceRegistrationClient client;
    private DeviceRegistrationProperties properties;
    private EventLogger eventLogger;
    private ReminderService reminderService;
    private LocalLicenseService localLicenseService;
    private RegistrationService service;

    @BeforeEach
    public void setUp() {
        client = Mockito.mock(DeviceRegistrationClient.class);
        properties = Mockito.mock(DeviceRegistrationProperties.class);
        eventLogger = Mockito.mock(EventLogger.class);
        reminderService = Mockito.mock(ReminderService.class);
        localLicenseService = Mockito.mock(LocalLicenseService.class);
        service = new RegistrationService(client, properties, eventLogger, reminderService, localLicenseService);
    }

    @Test
    public void testLocalModeNeverCallsCloudClient() {
        TosContainer localTos = new TosContainer("local", new Date(0), Collections.singletonMap("en", "local"));
        Mockito.when(localLicenseService.isLocalMode()).thenReturn(true);
        Mockito.when(localLicenseService.getLocalTosContainer()).thenReturn(localTos);

        TosContainer tos = service.getTosContainer();
        assertNotNull(tos);
        assertEquals("local", tos.getVersion());

        service.checkAndExecuteUpgrade();

        Mockito.verify(localLicenseService).getLocalTosContainer();
        Mockito.verifyNoInteractions(client);
        Mockito.verifyNoInteractions(properties);
        Mockito.verifyNoInteractions(eventLogger);
        Mockito.verifyNoInteractions(reminderService);
    }

    @Test
    public void testCloudOptInUsesCloudClient() {
        TosContainer cloudTos = new TosContainer("cloud", new Date(0), Collections.singletonMap("en", "cloud"));
        Mockito.when(localLicenseService.isLocalMode()).thenReturn(false);
        Mockito.when(client.getTosContainer()).thenReturn(cloudTos);
        Mockito.when(client.isUpgradeAvailable()).thenReturn(new UpgradeInfo(false));

        TosContainer tos = service.getTosContainer();
        assertEquals(cloudTos, tos);

        service.checkAndExecuteUpgrade();
        Mockito.verify(client).isUpgradeAvailable();
    }
}
