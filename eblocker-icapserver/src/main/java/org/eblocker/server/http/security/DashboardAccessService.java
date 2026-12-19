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
package org.eblocker.server.http.security;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.UserRole;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.http.utils.ControllerUtils;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.NotFoundException;

import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Shared ownership/scope helpers for dashboard routes.
 * <p>
 * A dashboard device is identified by the IP address of the HTTP request. Its operating user determines
 * which devices, users and parental control profiles may be accessed. A PARENT operating user is allowed to
 * manage the profiles of CHILD users (the parental control dashboard cards), but no dashboard user may modify
 * its own profile or the profile of another PARENT/OTHER/limited user.
 */
@Singleton
public class DashboardAccessService {

    private final DeviceService deviceService;
    private final UserService userService;
    private final ParentalControlService parentalControlService;

    @Inject
    public DashboardAccessService(DeviceService deviceService,
                                  UserService userService,
                                  ParentalControlService parentalControlService) {
        this.deviceService = deviceService;
        this.userService = userService;
        this.parentalControlService = parentalControlService;
    }

    public Device getRequestingDevice(Request request) {
        IpAddress ip = ControllerUtils.getRequestIPAddress(request);
        if (ip == null) {
            throw new BadRequestException("Could not get client's IP address");
        }
        Device device = deviceService.getDeviceByIp(ip);
        if (device == null) {
            throw new NotFoundException("Could not find device with IP " + ip);
        }
        return device;
    }

    public Device getDeviceById(String deviceId) {
        return deviceService.getDeviceById(deviceId);
    }

    public UserModule getOperatingUser(Device device) {
        if (device == null) {
            return null;
        }
        return userService.getUserById(device.getOperatingUser());
    }

    public boolean isChildOperatingUser(Device device) {
        UserModule operatingUser = getOperatingUser(device);
        return operatingUser != null && UserRole.CHILD.equals(operatingUser.getUserRole());
    }

    public boolean isTorEnabled(Device device) {
        return device != null && device.isUseAnonymizationService() && device.isRoutedThroughTor();
    }

    public boolean canAccessUser(Device requestingDevice, int userId, Device accessedDevice, boolean allowParentChild) {
        if (requestingDevice == null) {
            return false;
        }
        if (requestingDevice.getOperatingUser() == userId) {
            return true; // operating user can access his/her own settings
        }
        if (requestingDevice.getAssignedUser() == userId) {
            return true; // user assigned to the requesting device
        }
        if (accessedDevice != null && accessedDevice.getAssignedUser() == userId) {
            return true; // operating user can access settings of the user assigned to an accessible device
        }
        if (allowParentChild) {
            UserModule requestingUser = getOperatingUser(requestingDevice);
            UserModule targetUser = userService.getUserById(userId);
            if (requestingUser != null && UserRole.PARENT.equals(requestingUser.getUserRole())
                    && targetUser != null && UserRole.CHILD.equals(targetUser.getUserRole())) {
                return true;
            }
        }
        return false;
    }

    public Set<Integer> getReadableProfileIds(Device requestingDevice) {
        if (requestingDevice == null) {
            return Collections.emptySet();
        }
        Set<Integer> profileIds = new HashSet<>();
        Set<Integer> userIds = new HashSet<>();
        userIds.add(requestingDevice.getOperatingUser());
        userIds.add(requestingDevice.getAssignedUser());
        int operatingUser = requestingDevice.getOperatingUser();
        deviceService.getDevices(true).stream()
                .filter(device -> device.getOperatingUser() == operatingUser)
                .forEach(device -> userIds.add(device.getAssignedUser()));
        for (Integer userId : userIds) {
            addProfileId(profileIds, userService.getUserById(userId));
        }

        UserModule operating = getOperatingUser(requestingDevice);
        if (operating != null && UserRole.PARENT.equals(operating.getUserRole())) {
            // Parental control cards allow a parent to view/manage the profiles of all child users.
            for (UserModule user : userService.getUsers(false)) {
                if (UserRole.CHILD.equals(user.getUserRole())) {
                    addProfileId(profileIds, user);
                }
            }
        }
        return profileIds;
    }

    public boolean canReadProfile(Device requestingDevice, int profileId) {
        return getReadableProfileIds(requestingDevice).contains(profileId);
    }

    public boolean canUpdateProfile(Device requestingDevice, int profileId) {
        UserModule operatingUser = getOperatingUser(requestingDevice);
        if (operatingUser == null || !UserRole.PARENT.equals(operatingUser.getUserRole())) {
            return false;
        }
        return userService.getUsers(false).stream()
                .anyMatch(user -> UserRole.CHILD.equals(user.getUserRole())
                        && Objects.equals(user.getAssociatedProfileId(), profileId));
    }

    public boolean profileExists(int profileId) {
        return parentalControlService.getProfile(profileId) != null;
    }

    public Set<String> getAccessibleDeviceIds(Device requestingDevice) {
        if (requestingDevice == null) {
            return Collections.emptySet();
        }
        int operatingUser = requestingDevice.getOperatingUser();
        return deviceService.getDevices(true).stream()
                .filter(device -> device.getOperatingUser() == operatingUser)
                .map(Device::getId)
                .collect(Collectors.toSet());
    }

    private static void addProfileId(Set<Integer> profileIds, UserModule user) {
        if (user != null && user.getAssociatedProfileId() != null) {
            profileIds.add(user.getAssociatedProfileId());
        }
    }
}
