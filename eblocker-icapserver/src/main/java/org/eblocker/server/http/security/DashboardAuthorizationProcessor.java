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

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import io.netty.buffer.ByteBuf;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.web.Preprocessor;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Route;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * This pre-processor verifies that the current dashboard user has access to routes that are flagged with
 * VERIFY_DEVICE_ID, VERIFY_USER_ID, VERIFY_PROFILE_ID or VERIFY_PROFILE_UPDATE.
 * <p>
 * If a route is flagged with VERIFY_DEVICE_ID it must contain a parameter {deviceId}, either as a path/query/header
 * parameter or as a "deviceId" field in a JSON request body. The special value "me" refers to the requesting device.
 * <p>
 * If a route is flagged with VERIFY_USER_ID it must contain a parameter {userId}, either as a path/query/header
 * parameter or as a "userId" field in a JSON request body. With ALLOW_PARENT_CHILD_ACCESS a PARENT operating user
 * may additionally access CHILD users (used by the parental control usage cards).
 * <p>
 * If a route is flagged with VERIFY_PROFILE_ID or VERIFY_PROFILE_UPDATE it must contain a parameter {id} (profile ID),
 * either as a path/query/header parameter or as an "id" field in a JSON request body. A dashboard device may only
 * access profiles of its operating user, users assigned to accessible devices, and - for PARENT users - profiles
 * of CHILD users. Updating profile settings through the dashboard requires a PARENT operating user and is limited
 * to profiles belonging to a CHILD user.
 * <p>
 * Additional flags verify the state of the requesting device (VERIFY_REQUESTING_DEVICE, VERIFY_DEVICE_TOR_ENABLED,
 * VERIFY_DEVICE_SSL_ENABLED) or its operating user role (DENY_CHILD_ACCESS).
 * <p>
 * A user logged in as admin can access all devices, users and profiles.
 *
 * Note: during the boot phase this pre-processor runs uninitialized. There is no DB connection yet,
 * so authorization of flagged routes is refused. But to show the boot screen, other routes must be
 * allowed.
 */
@Singleton
@SubSystemService(value = SubSystem.SERVICES, allowUninitializedCalls = true)
public class DashboardAuthorizationProcessor implements Preprocessor {
    private static final Logger LOG = LoggerFactory.getLogger(DashboardAuthorizationProcessor.class);

    public static final String VERIFY_DEVICE_ID = "VERIFY_DEVICE_ID";
    public static final String VERIFY_USER_ID = "VERIFY_USER_ID";
    public static final String VERIFY_PROFILE_ID = "VERIFY_PROFILE_ID";
    public static final String VERIFY_PROFILE_UPDATE = "VERIFY_PROFILE_UPDATE";
    public static final String VERIFY_REQUESTING_DEVICE = "VERIFY_REQUESTING_DEVICE";
    public static final String VERIFY_DEVICE_TOR_ENABLED = "VERIFY_DEVICE_TOR_ENABLED";
    public static final String VERIFY_DEVICE_SSL_ENABLED = "VERIFY_DEVICE_SSL_ENABLED";
    public static final String ALLOW_PARENT_CHILD_ACCESS = "ALLOW_PARENT_CHILD_ACCESS";
    public static final String DENY_CHILD_ACCESS = "DENY_CHILD_ACCESS";
    public static final String DEVICE_ID_KEY = "deviceId";
    public static final String USER_ID_KEY = "userId";
    public static final String PROFILE_ID_KEY = "id";

    private final Provider<DashboardAccessService> dashboardAccessServiceProvider;
    private DashboardAccessService dashboardAccessService; // only after initialization, because it needs the database

    @Inject
    public DashboardAuthorizationProcessor(Provider<DashboardAccessService> dashboardAccessServiceProvider) {
        this.dashboardAccessServiceProvider = dashboardAccessServiceProvider;
    }

    @SubSystemInit
    public void init() {
        dashboardAccessService = dashboardAccessServiceProvider.get();
    }

    @Override
    public void process(Request request) {
        Route route = request.getResolvedRoute();

        if (requiresAuthorization(route)) {
            AppContext appContext = getAppContext(request);
            if (appContext == AppContext.ADMINDASHBOARD) {
                return; // Admin can access any device, user or profile
            }

            if (dashboardAccessService == null) {
                throw new UnauthorizedException("Dashboard authorization not initialized yet");
            }
            Device requestingDevice = dashboardAccessService.getRequestingDevice(request);
            Map<String, Object> bodyParameters = readBodyParameters(request);
            Device accessedDevice = null;

            if (route.isFlagged(VERIFY_DEVICE_ID)) {
                String headerDeviceId = request.getHeader(DEVICE_ID_KEY);
                String bodyDeviceId = asString(bodyParameters.get(DEVICE_ID_KEY));
                if (headerDeviceId == null && bodyDeviceId == null) {
                    accessedDevice = verifyDeviceAccess(null, requestingDevice);
                } else {
                    if (headerDeviceId != null) {
                        accessedDevice = verifyDeviceAccess(headerDeviceId, requestingDevice);
                    }
                    // A controller may read the target device from the JSON body while query/path headers take
                    // precedence in this preprocessor, so both values must be authorized if both are present.
                    if (bodyDeviceId != null && !bodyDeviceId.equals(headerDeviceId)) {
                        accessedDevice = verifyDeviceAccess(bodyDeviceId, requestingDevice);
                    }
                }
            }

            if (route.isFlagged(VERIFY_USER_ID)) {
                boolean allowParentChild = route.isFlagged(ALLOW_PARENT_CHILD_ACCESS);
                String headerUserId = request.getHeader(USER_ID_KEY);
                String bodyUserId = asString(bodyParameters.get(USER_ID_KEY));
                if (headerUserId == null && bodyUserId == null) {
                    verifyUserAccess(null, requestingDevice, accessedDevice, allowParentChild);
                } else {
                    if (headerUserId != null) {
                        verifyUserAccess(headerUserId, requestingDevice, accessedDevice, allowParentChild);
                    }
                    if (bodyUserId != null && !bodyUserId.equals(headerUserId)) {
                        verifyUserAccess(bodyUserId, requestingDevice, accessedDevice, allowParentChild);
                    }
                }
            }

            if (route.isFlagged(VERIFY_PROFILE_ID) || route.isFlagged(VERIFY_PROFILE_UPDATE)) {
                boolean update = route.isFlagged(VERIFY_PROFILE_UPDATE);
                String headerProfileId = request.getHeader(PROFILE_ID_KEY);
                String bodyProfileId = asString(bodyParameters.get(PROFILE_ID_KEY));
                if (headerProfileId == null && bodyProfileId == null) {
                    verifyProfileAccess(null, requestingDevice, update);
                } else {
                    if (headerProfileId != null) {
                        verifyProfileAccess(headerProfileId, requestingDevice, update);
                    }
                    if (bodyProfileId != null && !bodyProfileId.equals(headerProfileId)) {
                        verifyProfileAccess(bodyProfileId, requestingDevice, update);
                    }
                }
            }

            if (route.isFlagged(VERIFY_DEVICE_TOR_ENABLED)
                    && !dashboardAccessService.isTorEnabled(requestingDevice)) {
                throw new UnauthorizedException("Requesting device " + requestingDevice.getId()
                        + " is not routed through Tor");
            }

            if (route.isFlagged(VERIFY_DEVICE_SSL_ENABLED)
                    && !requestingDevice.isSslEnabled()) {
                throw new UnauthorizedException("Requesting device " + requestingDevice.getId()
                        + " does not have SSL enabled");
            }

            if (route.isFlagged(DENY_CHILD_ACCESS)
                    && dashboardAccessService.isChildOperatingUser(requestingDevice)) {
                throw new ForbiddenException("Operating user of device " + requestingDevice.getId()
                        + " is not permitted to access this resource");
            }
        }
    }

    private static boolean requiresAuthorization(Route route) {
        return route.isFlagged(VERIFY_DEVICE_ID)
                || route.isFlagged(VERIFY_USER_ID)
                || route.isFlagged(VERIFY_PROFILE_ID)
                || route.isFlagged(VERIFY_PROFILE_UPDATE)
                || route.isFlagged(VERIFY_REQUESTING_DEVICE)
                || route.isFlagged(VERIFY_DEVICE_TOR_ENABLED)
                || route.isFlagged(VERIFY_DEVICE_SSL_ENABLED)
                || route.isFlagged(DENY_CHILD_ACCESS);
    }

    private Device verifyDeviceAccess(String deviceId, Device requestingDevice) {
        if (deviceId == null) {
            throw new BadRequestException("Required parameter 'deviceId' not set in Request");
        }
        if ("me".equals(deviceId) || deviceId.equals(requestingDevice.getId())) {
            return requestingDevice; // Device can access its own settings
        }
        Device accessedDevice = dashboardAccessService.getDeviceById(deviceId);
        if (accessedDevice == null) {
            throw new NotFoundException("Could not find device " + deviceId + " in DB");
        }
        if (requestingDevice.getOperatingUser() == accessedDevice.getOperatingUser()) {
            return accessedDevice; // Operating user can access other devices he/she operates
        }
        throw new UnauthorizedException("Operating user " + requestingDevice.getOperatingUser() +
                " of device " + requestingDevice.getId() +
                " is not authorized to access settings of device " + deviceId);
    }

    private void verifyUserAccess(String userIdStr, Device requestingDevice, Device accessedDevice,
                                  boolean allowParentChild) {
        if (userIdStr == null) {
            throw new BadRequestException("Required parameter 'userId' not set in Request");
        }
        int userId;
        try {
            userId = Integer.parseInt(userIdStr);
        } catch (NumberFormatException e) {
            throw new BadRequestException("Invalid parameter 'userId' in Request: " + userIdStr);
        }
        if (dashboardAccessService.canAccessUser(requestingDevice, userId, accessedDevice, allowParentChild)) {
            return;
        }
        throw new UnauthorizedException("Operating user " + requestingDevice.getOperatingUser() +
                " of device " + requestingDevice.getId() +
                " is not authorized to access settings of user " + userIdStr);
    }

    private void verifyProfileAccess(String profileIdStr, Device requestingDevice, boolean update) {
        if (profileIdStr == null) {
            throw new BadRequestException("Required parameter 'id' not set in Request");
        }
        int profileId;
        try {
            profileId = Integer.parseInt(profileIdStr);
        } catch (NumberFormatException e) {
            throw new BadRequestException("Invalid parameter 'id' in Request: " + profileIdStr);
        }
        if (!dashboardAccessService.profileExists(profileId)) {
            throw new NotFoundException("Could not find profile " + profileId + " in DB");
        }
        boolean allowed = update
                ? dashboardAccessService.canUpdateProfile(requestingDevice, profileId)
                : dashboardAccessService.canReadProfile(requestingDevice, profileId);
        if (!allowed) {
            throw new UnauthorizedException("Operating user " + requestingDevice.getOperatingUser() +
                    " of device " + requestingDevice.getId() +
                    " is not authorized to " + (update ? "update" : "read") + " profile " + profileId);
        }
    }

    private Map<String, Object> readBodyParameters(Request request) {
        ByteBuf body = request.getBody();
        if (body == null || !body.isReadable()) {
            return Collections.emptyMap();
        }
        int readerIndex = body.readerIndex();
        try {
            Object parsed = request.getBodyAs(Map.class);
            if (parsed instanceof Map) {
                Map<String, Object> result = new HashMap<>();
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) parsed).entrySet()) {
                    if (entry.getKey() != null) {
                        result.put(String.valueOf(entry.getKey()), entry.getValue());
                    }
                }
                return result;
            }
        } catch (RuntimeException e) {
            LOG.debug("Could not parse request body for dashboard authorization parameters: {}", e.getMessage());
        } finally {
            body.readerIndex(readerIndex);
        }
        return Collections.emptyMap();
    }

    private static String asString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String) {
            return (String) value;
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        return null;
    }

    private AppContext getAppContext(Request request) {
        AppContext appContext = (AppContext) request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT);
        if (appContext == null) {
            throw new EblockerException("Could not get app context");
        }
        return appContext;
    }
}
