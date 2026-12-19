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

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UserProfileModule;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.DashboardAccessService;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ParentalControlSearchEngineConfigService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.ParentalControlUsageService;
import org.eblocker.server.http.web.Request;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ParentalControlControllerImplTest {

    @Test
    public void dashboardProfileListIsFilteredToReadableProfiles() {
        ParentalControlService parentalControlService = Mockito.mock(ParentalControlService.class);
        DeviceService deviceService = Mockito.mock(DeviceService.class);
        DashboardAccessService accessService = Mockito.mock(DashboardAccessService.class);
        UserProfileModule ownProfile = Mockito.mock(UserProfileModule.class);
        UserProfileModule otherProfile = Mockito.mock(UserProfileModule.class);
        Mockito.when(ownProfile.getId()).thenReturn(100);
        Mockito.when(otherProfile.getId()).thenReturn(200);
        Mockito.when(parentalControlService.getProfiles()).thenReturn(Arrays.asList(ownProfile, otherProfile));
        Device device = new Device();
        IpAddress ip = IpAddress.parse("192.168.1.27");
        Mockito.when(deviceService.getDeviceByIp(ip)).thenReturn(device);
        Mockito.when(accessService.getReadableProfileIds(device)).thenReturn(Set.of(100));

        ParentalControlControllerImpl controller = new ParentalControlControllerImpl(
                null, null,
                parentalControlService,
                Mockito.mock(ParentalControlUsageService.class),
                Mockito.mock(ParentalControlSearchEngineConfigService.class),
                deviceService,
                accessService);

        Request request = Mockito.mock(Request.class);
        ControllerTestUtils.setIpAddressOfMockRequest(ip, request);
        Mockito.when(request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT)).thenReturn(AppContext.DASHBOARD);

        List<UserProfileModule> result = controller.getProfiles(request, null);
        assertEquals(Collections.singletonList(ownProfile), result);
    }

    @Test
    public void adminDashboardProfileListIsNotFiltered() {
        ParentalControlService parentalControlService = Mockito.mock(ParentalControlService.class);
        UserProfileModule profile = Mockito.mock(UserProfileModule.class);
        Mockito.when(parentalControlService.getProfiles()).thenReturn(Collections.singletonList(profile));
        ParentalControlControllerImpl controller = new ParentalControlControllerImpl(
                null, null,
                parentalControlService,
                Mockito.mock(ParentalControlUsageService.class),
                Mockito.mock(ParentalControlSearchEngineConfigService.class),
                Mockito.mock(DeviceService.class),
                Mockito.mock(DashboardAccessService.class));
        Request request = Mockito.mock(Request.class);
        Mockito.when(request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT)).thenReturn(AppContext.ADMINDASHBOARD);

        assertEquals(Collections.singletonList(profile), controller.getProfiles(request, null));
    }
}
