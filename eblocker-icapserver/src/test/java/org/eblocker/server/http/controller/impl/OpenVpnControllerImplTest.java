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
import org.eblocker.server.common.data.openvpn.OpenVpnProfile;
import org.eblocker.server.common.data.openvpn.VpnLoginCredentials;
import org.eblocker.server.common.data.openvpn.VpnProfile;
import org.eblocker.server.common.data.openvpn.VpnStatus;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.eblocker.server.common.openvpn.configuration.OpenVpnConfigurator;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.service.AnonymousService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenVpnControllerImplTest {

    private OpenVpnService openVpnService;
    private DeviceService deviceService;
    private OpenVpnControllerImpl controller;
    private Response response;

    @BeforeEach
    void setUp() {
        openVpnService = Mockito.mock(OpenVpnService.class);
        deviceService = Mockito.mock(DeviceService.class);
        controller = new OpenVpnControllerImpl(
                Mockito.mock(AnonymousService.class),
                openVpnService,
                Mockito.mock(SessionStore.class),
                deviceService,
                Mockito.mock(OpenVpnConfigurator.class));
        response = new Response();
    }

    @Test
    void adminConsoleGetsFullVpnProfilesWhileDashboardGetsSanitizedProfiles() {
        OpenVpnProfile adminProfile = createProfile(7, "admin-user");
        OpenVpnProfile dashboardProfile = createProfile(7, "****");
        Mockito.when(openVpnService.getVpnProfiles()).thenReturn(List.of(adminProfile));
        Mockito.when(openVpnService.getVpnProfilesForDashboard()).thenReturn(List.of(dashboardProfile));

        Request adminRequest = requestWithAppContext(AppContext.ADMINCONSOLE);
        assertEquals(List.of(adminProfile), new ArrayList<>(controller.getProfiles(adminRequest, response)));
        Mockito.verify(openVpnService).getVpnProfiles();
        Mockito.verify(openVpnService, Mockito.never()).getVpnProfilesForDashboard();

        Request dashboardRequest = requestWithAppContext(AppContext.DASHBOARD);
        assertEquals(List.of(dashboardProfile), new ArrayList<>(controller.getProfiles(dashboardRequest, response)));
        assertEquals("****", controller.getProfiles(dashboardRequest, response).iterator().next()
                .getLoginCredentials().getUsername());
        Mockito.verify(openVpnService, Mockito.times(2)).getVpnProfilesForDashboard();
    }

    @Test
    void dashboardVpnStatusFiltersDeviceIdsToAccessibleDevices() {
        Device currentDevice = createDevice("dev1", 5);
        Device sameOperatingUserDevice = createDevice("dev2", 5);
        Device otherUserDevice = createDevice("dev3", 7);
        IpAddress ip = IpAddress.parse("192.168.1.10");
        Mockito.when(deviceService.getDeviceByIp(ip)).thenReturn(currentDevice);
        Mockito.when(deviceService.getDevices(true)).thenReturn(Arrays.asList(currentDevice, sameOperatingUserDevice, otherUserDevice));

        OpenVpnProfile profile = new OpenVpnProfile(3, "profile");
        Mockito.when(openVpnService.getVpnProfileById(3)).thenReturn(profile);
        Mockito.when(openVpnService.getStatus(profile)).thenAnswer(invocation -> createStatus("dev1", "dev2", "dev3"));

        Request dashboardRequest = requestWithAppContext(AppContext.DASHBOARD);
        ControllerTestUtils.setIpAddressOfMockRequest(ip, dashboardRequest);
        Mockito.when(dashboardRequest.getHeader("id")).thenReturn("3");

        VpnStatus filtered = controller.getVpnStatus(dashboardRequest, response);
        assertEquals(Set.of("dev1", "dev2"), filtered.getDevices());
        assertTrue(filtered.getErrors().isEmpty());

        Mockito.when(openVpnService.getStatus(profile)).thenAnswer(invocation -> createStatus("dev1", "dev2", "dev3"));
        Request adminRequest = requestWithAppContext(AppContext.ADMINDASHBOARD);
        ControllerTestUtils.setIpAddressOfMockRequest(ip, adminRequest);
        Mockito.when(adminRequest.getHeader("id")).thenReturn("3");
        VpnStatus unfiltered = controller.getVpnStatus(adminRequest, response);
        assertEquals(Set.of("dev1", "dev2", "dev3"), unfiltered.getDevices());
        assertEquals(List.of("provider log line"), unfiltered.getErrors());
    }

    @Test
    void dashboardStatusByDeviceFiltersDeviceIdsAndHandlesUnknownRequestingDevice() {
        Device currentDevice = createDevice("dev1", 5);
        Device sameOperatingUserDevice = createDevice("dev2", 5);
        Device otherUserDevice = createDevice("dev3", 7);
        IpAddress ip = IpAddress.parse("192.168.1.10");
        Mockito.when(deviceService.getDeviceByIp(ip)).thenReturn(currentDevice);
        Mockito.when(deviceService.getDevices(true)).thenReturn(Arrays.asList(currentDevice, sameOperatingUserDevice, otherUserDevice));
        Mockito.when(deviceService.getDeviceById("dev1")).thenReturn(currentDevice);
        Mockito.when(openVpnService.getStatusByDevice(currentDevice)).thenAnswer(invocation -> createStatus("dev1", "dev2", "dev3"));

        Request dashboardRequest = requestWithAppContext(AppContext.DASHBOARD);
        ControllerTestUtils.setIpAddressOfMockRequest(ip, dashboardRequest);
        Mockito.when(dashboardRequest.getHeader("deviceId")).thenReturn("dev1");
        VpnStatus filtered = controller.getVpnStatusByDevice(dashboardRequest, response);
        assertEquals(Set.of("dev1", "dev2"), filtered.getDevices());
        assertTrue(filtered.getErrors().isEmpty());

        IpAddress unknownIp = IpAddress.parse("192.168.1.99");
        Request unknownDeviceRequest = requestWithAppContext(AppContext.DASHBOARD);
        ControllerTestUtils.setIpAddressOfMockRequest(unknownIp, unknownDeviceRequest);
        Mockito.when(unknownDeviceRequest.getHeader("deviceId")).thenReturn("dev1");
        VpnStatus empty = controller.getVpnStatusByDevice(unknownDeviceRequest, response);
        assertTrue(empty.getDevices().isEmpty());
    }

    private Request requestWithAppContext(AppContext appContext) {
        Request request = Mockito.mock(Request.class);
        Mockito.when(request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT)).thenReturn(appContext);
        return request;
    }

    private OpenVpnProfile createProfile(int id, String username) {
        OpenVpnProfile profile = new OpenVpnProfile(id, "profile-" + id);
        VpnLoginCredentials credentials = new VpnLoginCredentials();
        credentials.setUsername(username);
        credentials.setPassword("****");
        profile.setLoginCredentials(credentials);
        return profile;
    }

    private Device createDevice(String id, int operatingUser) {
        Device device = new Device();
        device.setId(id);
        device.setOperatingUser(operatingUser);
        return device;
    }

    private VpnStatus createStatus(String... deviceIds) {
        VpnStatus status = new VpnStatus();
        status.setProfileId(3);
        status.setActive(true);
        status.setDevices(new HashSet<>(Arrays.asList(deviceIds)));
        status.setErrors(List.of("provider log line"));
        return status;
    }
}
