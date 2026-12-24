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
package org.eblocker.server.common.network;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.service.FeatureToggleRouter;
import org.eblocker.server.http.service.DeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.Optional;

/**
 * Resolves unknown IPv6 addresses of existing devices synchronously from the kernel
 * neighbor table. This closes the race between the first request from a freshly
 * generated IPv6 privacy address and the asynchronous NDP listener/Redis learning path.
 */
@Singleton
public class NeighborDeviceResolver {
    private static final Logger log = LoggerFactory.getLogger(NeighborDeviceResolver.class);
    private static final int LOCK_COUNT = 64;

    private final DeviceService deviceService;
    private final DeviceIpUpdater deviceIpUpdater;
    private final NeighborTable neighborTable;
    private final FeatureToggleRouter featureToggleRouter;
    private final Object[] locks = new Object[LOCK_COUNT];

    @Inject
    public NeighborDeviceResolver(DeviceService deviceService,
                                  DeviceIpUpdater deviceIpUpdater,
                                  NeighborTable neighborTable,
                                  FeatureToggleRouter featureToggleRouter) {
        this.deviceService = deviceService;
        this.deviceIpUpdater = deviceIpUpdater;
        this.neighborTable = neighborTable;
        this.featureToggleRouter = featureToggleRouter;
        for (int i = 0; i < locks.length; ++i) {
            locks[i] = new Object();
        }
    }

    public Device findOrLearnDevice(IpAddress ipAddress) {
        if (ipAddress == null) {
            return null;
        }
        Device device = deviceService.getDeviceByIp(ipAddress);
        if (device != null) {
            return device;
        }
        if (!(ipAddress instanceof Ip6Address) || !featureToggleRouter.isIp6Enabled()) {
            return null;
        }

        synchronized (lockFor(ipAddress)) {
            device = deviceService.getDeviceByIp(ipAddress);
            if (device != null) {
                return device;
            }

            Optional<String> hardwareAddress = neighborTable.findHardwareAddress(ipAddress);
            if (hardwareAddress.isEmpty()) {
                return null;
            }
            String deviceId = Device.ID_PREFIX + hardwareAddress.get().replace(":", "").toLowerCase(Locale.ROOT);
            Device knownDevice = deviceService.getDeviceById(deviceId);
            if (knownDevice == null || knownDevice.isGateway() || knownDevice.isEblocker()) {
                return null;
            }

            log.info("Learning IPv6 address {} from neighbor table for device {}", ipAddress, deviceId);
            try {
                deviceIpUpdater.refresh(deviceId, ipAddress);
            } catch (RuntimeException e) {
                log.warn("Failed to learn IPv6 address {} for device {}: {}", ipAddress, deviceId, e.getMessage());
                return null;
            }
            Device resolved = deviceService.getDeviceByIp(ipAddress);
            return resolved != null ? resolved : knownDevice;
        }
    }

    private Object lockFor(IpAddress ipAddress) {
        return locks[Math.floorMod(ipAddress.hashCode(), locks.length)];
    }
}
