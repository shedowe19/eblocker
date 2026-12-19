/*
 * Copyright 2021 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.http.security;

import com.google.inject.Provider;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.TestDeviceFactory;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.UserProfileModule;
import org.eblocker.server.common.data.UserRole;
import org.eblocker.server.http.controller.impl.ControllerTestUtils;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Route;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class DashboardAuthorizationProcessorTest {
    private static final int USER_ID = 23;
    private static final int OTHER_USER_ID = 42;
    private static final int CHILD_USER_ID = 25;
    private static final int OWN_PROFILE_ID = 100;
    private static final int OTHER_PROFILE_ID = 200;
    private static final int CHILD_PROFILE_ID = 300;

    private DashboardAuthorizationProcessor processor;
    private DeviceService deviceService;
    private UserService userService;
    private ParentalControlService parentalControlService;
    private Request request;
    private Route route;
    private Device currentDevice;
    private Device secondDevice;
    private Device otherUsersDevice;
    private Device childDevice;

    @BeforeEach
    public void setUp() throws Exception {
        deviceService = Mockito.mock(DeviceService.class);
        userService = Mockito.mock(UserService.class);
        parentalControlService = Mockito.mock(ParentalControlService.class);
        request = Mockito.mock(Request.class);
        route = Mockito.mock(Route.class);
        Mockito.when(request.getResolvedRoute()).thenReturn(route);
        DashboardAccessService dashboardAccessService =
                new DashboardAccessService(deviceService, userService, parentalControlService);
        Provider<DashboardAccessService> provider = Mockito.mock(Provider.class);
        Mockito.when(provider.get()).thenReturn(dashboardAccessService);
        processor = new DashboardAuthorizationProcessor(provider);

        TestDeviceFactory tdf = new TestDeviceFactory(deviceService);
        currentDevice = tdf.createDevice("abcdef000023", "192.168.1.27", true);
        secondDevice = tdf.createDevice("abcdef000024", "192.168.1.29", true);
        otherUsersDevice = tdf.createDevice("abcdef000042", "192.168.1.42", true);
        childDevice = tdf.createDevice("abcdef000025", "192.168.1.25", true);
        currentDevice.setOperatingUser(USER_ID);
        secondDevice.setOperatingUser(USER_ID);
        otherUsersDevice.setOperatingUser(OTHER_USER_ID);
        childDevice.setOperatingUser(CHILD_USER_ID);
        currentDevice.setAssignedUser(USER_ID);
        secondDevice.setAssignedUser(USER_ID);
        otherUsersDevice.setAssignedUser(OTHER_USER_ID);
        childDevice.setAssignedUser(CHILD_USER_ID);
        tdf.addDevice(currentDevice);
        tdf.addDevice(secondDevice);
        tdf.addDevice(otherUsersDevice);
        tdf.addDevice(childDevice);
        tdf.commit();

        Map<Integer, UserModule> users = new HashMap<>();
        users.put(USER_ID, createUser(USER_ID, OWN_PROFILE_ID, UserRole.PARENT));
        users.put(OTHER_USER_ID, createUser(OTHER_USER_ID, OTHER_PROFILE_ID, UserRole.PARENT));
        users.put(CHILD_USER_ID, createUser(CHILD_USER_ID, CHILD_PROFILE_ID, UserRole.CHILD));
        Mockito.when(userService.getUserById(Mockito.anyInt()))
                .thenAnswer(invocation -> users.get(invocation.getArgument(0)));
        Mockito.when(userService.getUsers(Mockito.anyBoolean())).thenReturn(users.values());
        Mockito.when(parentalControlService.getProfile(Mockito.anyInt())).thenAnswer(invocation -> {
            int profileId = invocation.getArgument(0);
            return profileId == OWN_PROFILE_ID || profileId == OTHER_PROFILE_ID || profileId == CHILD_PROFILE_ID
                    ? Mockito.mock(UserProfileModule.class) : null;
        });

        IpAddress ipAddress = currentDevice.getIpAddresses().get(0);
        ControllerTestUtils.setIpAddressOfMockRequest(ipAddress, request);
    }

    private static UserModule createUser(int id, int profileId, UserRole role) {
        return new UserModule(id, profileId, "user" + id, null, null, role, false, null, null, null, null, null);
    }

    @Test
    public void passUnflaggedRequests() {
        processor.init();
        processor.process(request);
    }

    @Test
    public void adminMayAccessAnyDevice() {
        processor.init();
        setAppContext(AppContext.ADMINDASHBOARD);
        flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        processor.process(request);
    }

    @Test
    public void userMayAccessCurrentDevice() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        setRequestHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY, currentDevice.getId());
        flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        processor.process(request);
    }

    @Test
    public void userMayAccessSecondDevice() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        setRequestHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY, secondDevice.getId());
        flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        processor.process(request);
    }

    @Test
    public void meRefersToCurrentDevice() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        setRequestHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY, "me");
        flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
        processor.process(request);
    }

    @Test
    public void deviceIdAndUserIdCanBeReadFromJsonBody() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        secondDevice.setAssignedUser(OTHER_USER_ID);
        Mockito.when(route.isFlagged(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID)).thenReturn(true);
        Mockito.when(route.isFlagged(DashboardAuthorizationProcessor.VERIFY_USER_ID)).thenReturn(true);
        ByteBuf body = Unpooled.copiedBuffer("{\"deviceId\":\"" + secondDevice.getId() + "\",\"userId\":" + OTHER_USER_ID + "}",
                StandardCharsets.UTF_8);
        Mockito.when(request.getBody()).thenReturn(body);
        Mockito.when(request.getBodyAs(Map.class)).thenReturn(Map.of(
                "deviceId", secondDevice.getId(),
                "userId", OTHER_USER_ID));

        processor.process(request);

        assertEquals(0, body.readerIndex());
    }

    @Test
    public void bodyDeviceIdMustAlsoBeAuthorizedWhenHeaderDiffers() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
            setRequestHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY, currentDevice.getId());
            ByteBuf body = Unpooled.copiedBuffer("{\"deviceId\":\"" + otherUsersDevice.getId() + "\"}",
                    StandardCharsets.UTF_8);
            Mockito.when(request.getBody()).thenReturn(body);
            Mockito.when(request.getBodyAs(Map.class)).thenReturn(Map.of("deviceId", otherUsersDevice.getId()));

            processor.process(request);
        });
    }

    @Test
    public void userMayNotAccessOtherUsersDevice() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY, otherUsersDevice.getId());
            flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
            processor.process(request);
        });
    }

    @Test
    public void adminMayAccessAnyUser() {
        processor.init();
        setAppContext(AppContext.ADMINDASHBOARD);
        flagRoute(DashboardAuthorizationProcessor.VERIFY_USER_ID);
        processor.process(request);
    }

    @Test
    public void userMayAccessOwnSettings() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        setRequestHeader(DashboardAuthorizationProcessor.USER_ID_KEY, Integer.toString(USER_ID));
        flagRoute(DashboardAuthorizationProcessor.VERIFY_USER_ID);
        processor.process(request);
    }

    @Test
    public void userMayNotAccessOtherUsersSettings() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.USER_ID_KEY, Integer.toString(OTHER_USER_ID));
            flagRoute(DashboardAuthorizationProcessor.VERIFY_USER_ID);
            processor.process(request);
        });
    }

    @Test
    public void parentMayAccessChildUserUsageWhenFlagged() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        setRequestHeader(DashboardAuthorizationProcessor.USER_ID_KEY, Integer.toString(CHILD_USER_ID));
        flagRoute(DashboardAuthorizationProcessor.VERIFY_USER_ID);
        flagRoute(DashboardAuthorizationProcessor.ALLOW_PARENT_CHILD_ACCESS);
        processor.process(request);
    }

    @Test
    public void parentMayNotAccessChildUserWithoutParentChildFlag() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.USER_ID_KEY, Integer.toString(CHILD_USER_ID));
            flagRoute(DashboardAuthorizationProcessor.VERIFY_USER_ID);
            processor.process(request);
        });
    }

    @Test
    public void parentMayNotAccessOtherParentEvenWithParentChildFlag() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.USER_ID_KEY, Integer.toString(OTHER_USER_ID));
            flagRoute(DashboardAuthorizationProcessor.VERIFY_USER_ID);
            flagRoute(DashboardAuthorizationProcessor.ALLOW_PARENT_CHILD_ACCESS);
            processor.process(request);
        });
    }

    @Test
    public void unknownDeviceId() {
        assertThrows(NotFoundException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY, "device:abcdef555555");
            flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
            processor.process(request);
        });
    }

    @Test
    public void unknownUserId() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.USER_ID_KEY, "99");
            flagRoute(DashboardAuthorizationProcessor.VERIFY_USER_ID);
            processor.process(request);
        });
    }

    @Test
    public void deviceIdMissing() {
        assertThrows(BadRequestException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
            processor.process(request);
        });
    }

    @Test
    public void userIdMissing() {
        assertThrows(BadRequestException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            flagRoute(DashboardAuthorizationProcessor.VERIFY_USER_ID);
            processor.process(request);
        });
    }

    @Test
    public void profileReadOwnProfileAllowed() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        setRequestHeader(DashboardAuthorizationProcessor.PROFILE_ID_KEY, Integer.toString(OWN_PROFILE_ID));
        flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_ID);
        processor.process(request);
    }

    @Test
    public void profileReadChildProfileAllowedForParent() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        setRequestHeader(DashboardAuthorizationProcessor.PROFILE_ID_KEY, Integer.toString(CHILD_PROFILE_ID));
        flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_ID);
        processor.process(request);
    }

    @Test
    public void profileReadOtherParentProfileDenied() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.PROFILE_ID_KEY, Integer.toString(OTHER_PROFILE_ID));
            flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_ID);
            processor.process(request);
        });
    }

    @Test
    public void profileUpdateChildProfileAllowedForParent() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        setRequestHeader(DashboardAuthorizationProcessor.PROFILE_ID_KEY, Integer.toString(CHILD_PROFILE_ID));
        flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
        processor.process(request);
    }

    @Test
    public void profileUpdateOwnProfileDenied() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.PROFILE_ID_KEY, Integer.toString(OWN_PROFILE_ID));
            flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
            processor.process(request);
        });
    }

    @Test
    public void profileUpdateOtherParentProfileDenied() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.PROFILE_ID_KEY, Integer.toString(OTHER_PROFILE_ID));
            flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
            processor.process(request);
        });
    }

    @Test
    public void profileUpdateChildProfileDeniedForChildOperatingUser() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            Mockito.when(deviceService.getDeviceByIp(currentDevice.getIpAddresses().get(0))).thenReturn(childDevice);
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.PROFILE_ID_KEY, Integer.toString(CHILD_PROFILE_ID));
            flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
            processor.process(request);
        });
    }

    @Test
    public void profileReadOwnProfileAllowedForChildOperatingUser() {
        processor.init();
        Mockito.when(deviceService.getDeviceByIp(currentDevice.getIpAddresses().get(0))).thenReturn(childDevice);
        setAppContext(AppContext.DASHBOARD);
        setRequestHeader(DashboardAuthorizationProcessor.PROFILE_ID_KEY, Integer.toString(CHILD_PROFILE_ID));
        flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_ID);
        processor.process(request);
    }

    @Test
    public void adminMayAccessAnyProfile() {
        processor.init();
        setAppContext(AppContext.ADMINDASHBOARD);
        flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_UPDATE);
        processor.process(request);
    }

    @Test
    public void profileIdMissing() {
        assertThrows(BadRequestException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_ID);
            processor.process(request);
        });
    }

    @Test
    public void unknownProfileId() {
        assertThrows(NotFoundException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.PROFILE_ID_KEY, "999");
            flagRoute(DashboardAuthorizationProcessor.VERIFY_PROFILE_ID);
            processor.process(request);
        });
    }

    @Test
    public void torEnabledDeviceMayRequestNewIdentity() {
        processor.init();
        currentDevice.setUseAnonymizationService(true);
        currentDevice.setRouteThroughTor(true);
        setAppContext(AppContext.DASHBOARD);
        flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_TOR_ENABLED);
        processor.process(request);
    }

    @Test
    public void deviceNotUsingTorMayNotRequestNewIdentity() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            setAppContext(AppContext.DASHBOARD);
            flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_TOR_ENABLED);
            processor.process(request);
        });
    }

    @Test
    public void sslEnabledDeviceMayUseSslWhitelistRoute() {
        processor.init();
        currentDevice.setSslEnabled(true);
        setAppContext(AppContext.DASHBOARD);
        flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_SSL_ENABLED);
        processor.process(request);
    }

    @Test
    public void sslDisabledDeviceMayNotUseSslWhitelistRoute() {
        assertThrows(UnauthorizedException.class, () -> {
            processor.init();
            currentDevice.setSslEnabled(false);
            setAppContext(AppContext.DASHBOARD);
            flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_SSL_ENABLED);
            processor.process(request);
        });
    }

    @Test
    public void childOperatingUserDeniedByDenyChildAccessFlag() {
        assertThrows(ForbiddenException.class, () -> {
            processor.init();
            Mockito.when(deviceService.getDeviceByIp(currentDevice.getIpAddresses().get(0))).thenReturn(childDevice);
            setAppContext(AppContext.DASHBOARD);
            flagRoute(DashboardAuthorizationProcessor.DENY_CHILD_ACCESS);
            processor.process(request);
        });
    }

    @Test
    public void parentOperatingUserAllowedByDenyChildAccessFlag() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        flagRoute(DashboardAuthorizationProcessor.DENY_CHILD_ACCESS);
        processor.process(request);
    }

    @Test
    public void requestingDeviceScopeResolvesRequestingDevice() {
        processor.init();
        setAppContext(AppContext.DASHBOARD);
        flagRoute(DashboardAuthorizationProcessor.VERIFY_REQUESTING_DEVICE);
        processor.process(request);
    }

    /*
    The DashboardAuthorizationProcessor is a pre-processor that runs
    uninitialized during the boot screen.
     */
    @Test
    public void uninitializedPassUnflaggedRequests() {
        processor.process(request);
    }

    @Test
    public void uninitializedRefuseAuthorization() {
        assertThrows(UnauthorizedException.class, () -> {
            setAppContext(AppContext.DASHBOARD);
            setRequestHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY, currentDevice.getId());
            flagRoute(DashboardAuthorizationProcessor.VERIFY_DEVICE_ID);
            processor.process(request);
        });
    }

    @Test
    public void uninitializedRefuseRequestingDeviceScope() {
        assertThrows(UnauthorizedException.class, () -> {
            setAppContext(AppContext.DASHBOARD);
            flagRoute(DashboardAuthorizationProcessor.VERIFY_REQUESTING_DEVICE);
            processor.process(request);
        });
    }

    private void setAppContext(AppContext appContext) {
        Mockito.when(request.getAttachment("appContext")).thenReturn(appContext);
    }

    private void setRequestHeader(String key, String value) {
        Mockito.when(request.getHeader(key)).thenReturn(value);
    }

    private void flagRoute(String flag) {
        Mockito.when(route.isFlagged(flag)).thenReturn(true);
    }
}
