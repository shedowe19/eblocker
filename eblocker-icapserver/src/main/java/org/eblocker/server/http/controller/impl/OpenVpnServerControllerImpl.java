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

import com.google.inject.Inject;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.OperatingSystemType;
import org.eblocker.server.common.exceptions.UpnpPortForwardingException;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.openvpn.server.OpenVpnClientConfigurationService;
import org.eblocker.server.common.openvpn.server.VpnServerStatus;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.http.controller.OpenVpnServerController;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.OpenVpnServerService;
import org.eblocker.server.http.utils.ControllerUtils;
import org.eblocker.server.http.utils.NormalizationUtils;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.InternalServerErrorException;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class OpenVpnServerControllerImpl implements OpenVpnServerController {
    private static final Logger log = LoggerFactory.getLogger(OpenVpnServerControllerImpl.class);
    private final OpenVpnServerService openVpnServerService;
    private final DeviceService deviceService;
    private final OpenVpnClientConfigurationService openVpnClientConfigurationService;
    private final DeviceRegistrationProperties deviceRegistrationProperties;
    private final NetworkStateMachine networkStateMachine;

    @Inject
    public OpenVpnServerControllerImpl(OpenVpnServerService openVpnServerService,
                                       OpenVpnClientConfigurationService openVpnClientConfigurationService,
                                       DeviceService deviceService,
                                       DeviceRegistrationProperties deviceRegistrationProperties,
                                       NetworkStateMachine networkStateMachine) {
        this.openVpnServerService = openVpnServerService;
        this.openVpnClientConfigurationService = openVpnClientConfigurationService;
        this.deviceService = deviceService;
        this.deviceRegistrationProperties = deviceRegistrationProperties;
        this.networkStateMachine = networkStateMachine;
    }

    @Override
    public VpnServerStatus getOpenVpnServerStatus(Request request, Response response) {
        log.info("getStatus");

        VpnServerStatus status = openVpnServerService.getOpenVpnServerStatus();
        AppContext appContext = request == null
                ? null
                : (AppContext) request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT);
        if (appContext == AppContext.DASHBOARD && status != null) {
            // The dashboard only needs running/first-start state and the host for the mobile card;
            // port-forwarding and external-address details remain admin-console metadata.
            status.setMappedPort(null);
            status.setExternalAddressType(null);
            status.setPortForwardingMode(null);
        }
        return status;
    }

    @Override
    public VpnServerStatus setOpenVpnServerStatus(Request request, Response response) {
        VpnServerStatus newStatus = request.getBodyAs(VpnServerStatus.class);
        log.info("setStatus {}", newStatus.isRunning());

        try {
            VpnServerStatus result = openVpnServerService.setOpenVpnServerStatus(newStatus);
            if (result.isRunning()) {
                openVpnServerService.enablePortForwarding();
            } else {
                openVpnServerService.disablePortForwarding();
            }
            return result;
        } catch (Exception e) {
            throw new InternalServerErrorException(e);
        }
    }

    @Override
    public void setPortForwarding(Request request, Response response) {
        String port = request.getHeader("port");
        log.info("setPortForwarding to {}", port);
        try {
            openVpnServerService.setAndMapExternalPortTemporarily(Integer.valueOf(port));
        } catch (UpnpPortForwardingException e) {
            throw new InternalServerErrorException(e);
        }
    }

    @Override
    public boolean resetOpenVpnServerStatus(Request request, Response response) {
        log.info("resetStatus");

        return openVpnServerService.resetOpenVpnServer();
    }

    @Override
    public List<String> getCertificates(Request request, Response response) throws IOException {
        List<String> certificates = getCertificates();
        AppContext appContext = (AppContext) request.getAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT);
        if (appContext == AppContext.DASHBOARD) {
            // A non-admin dashboard may only see certificate state of devices operated by the same operating user.
            IpAddress ipAddress = ControllerUtils.getRequestIPAddress(request);
            Device requestingDevice = ipAddress == null ? null : deviceService.getDeviceByIp(ipAddress);
            if (requestingDevice == null) {
                return new ArrayList<>();
            }
            Set<String> accessibleDeviceIds = deviceService.getDevices(true).stream()
                    .filter(device -> Objects.equals(device.getOperatingUser(), requestingDevice.getOperatingUser()))
                    .map(Device::getId)
                    .collect(Collectors.toSet());
            certificates.retainAll(accessibleDeviceIds);
        }
        return certificates;
    }

    private Device getDevice(Request request) throws UnsupportedEncodingException {
        String deviceId = decodeHeader(request.getHeader("deviceId"));

        if (deviceId == null) {
            return null;
        }
        return deviceService.getDeviceById(deviceId);
    }

    @Override
    public Object downloadClientConf(Request request, Response response) throws IOException {
        Device device = getDevice(request);

        if (device == null) {
            response.setResponseCode(HttpResponseStatus.BAD_REQUEST.code());
            return null;
        }

        if (!device.isEblockerMobileEnabled()) {
            log.warn("Device {} is not allowed to use eBlocker mobile", device.getId());
            response.setResponseCode(HttpResponseStatus.CONFLICT.code());
            return null;
        }

        if (!getCertificates().contains(device.getId())) {
            if (!setCertificate(device.getId())) {
                log.error("Could not create certificate for device {}", device.getId());
                response.setResponseCode(HttpResponseStatus.INTERNAL_SERVER_ERROR.code());
                return null;
            } else {
                log.info("Certificate for device {} created successfully.", device.getId());
            }
        }

        OperatingSystemType osType = getOsType(request);
        String downloadFilename = generateDownloadFileName(device, osType);
        response.setContentType("application/octet-stream");
        response.addHeader("Content-Disposition", "attachment; filename=\"" + downloadFilename + "\"");
        String stream = new String(openVpnClientConfigurationService.getOvpnProfile(device.getId(), osType));

        return Unpooled.wrappedBuffer(stream.getBytes());
    }

    private String generateDownloadFileName(Device device, OperatingSystemType osType) {
        return String.format("eBlockerMobile-%s-%s-%s.ovpn",
                NormalizationUtils.normalizeStringForFilename(deviceRegistrationProperties.getDeviceName(), 12,
                        "My_eBlocker"),
                NormalizationUtils.normalizeStringForFilename(device.getName(), 12, device.getId()),
                osType.getFriendyName());
    }

    @Override
    public String getOpenVpnFileName(Request request, Response response) throws IOException {
        Device device = getDevice(request);

        if (device == null) {
            response.setResponseCode(HttpResponseStatus.BAD_REQUEST.code());
            return null;
        }
        OperatingSystemType osType = getOsType(request);
        return generateDownloadFileName(device, osType);
    }

    private OperatingSystemType getOsType(Request request) throws UnsupportedEncodingException {
        OperatingSystemType osType = OperatingSystemType.OTHER;
        String type = decodeHeader(request.getHeader("deviceType"));

        if (type != null) {
            try {
                osType = OperatingSystemType.valueOf(type);
            } catch (IllegalArgumentException e) {
                log.warn("Unkown operating system.", e);
            }
        }

        return osType;
    }

    @Override
    public boolean enableDevice(Request request, Response response) throws IOException {
        Device device = getDevice(request);

        if (device == null) {
            log.warn("Enabling {}: Device not found.", decodeHeader(request.getHeader("deviceId")));
            response.setResponseCode(HttpResponseStatus.BAD_REQUEST.code());
            return false;
        }

        if (device.isEblockerMobileEnabled()) {
            log.warn("Device {} already enabled for eBlocker mobile", device.getId());
        } else {
            device.setMobileState(true);
            deviceService.updateDevice(device);
        }

        return true;
    }

    @Override
    public boolean disableDevice(Request request, Response response) throws IOException {
        Device device = getDevice(request);

        if (device == null) {
            log.warn("revoke of {}: Device not found.", decodeHeader(request.getHeader("deviceId")));
            response.setResponseCode(HttpResponseStatus.BAD_REQUEST.code());
            return false;
        }

        if (!device.isEblockerMobileEnabled()) {
            log.warn("Device {} is already disabled for eBlocker mobile, however trying to revoke certifcate if one exists.", device.getId());
            if (!getCertificates().contains(device.getId())) {
                return true;
            }
        }

        if (!revoke(device.getId())) {
            response.setResponseCode(HttpResponseStatus.INTERNAL_SERVER_ERROR.code());
            return false;
        }

        device.setMobileState(false);
        deviceService.updateDevice(device);

        return true;
    }

    @Override
    public boolean setPrivateNetworkAccess(Request request, Response response) throws IOException {
        boolean privateNetworkAccess = request.getBodyAs(Boolean.class);
        Device device = getDevice(request);
        if (device == null) {
            throw new BadRequestException("device unavailable");
        }
        device.setMobilePrivateNetworkAccess(privateNetworkAccess);
        deviceService.updateDevice(device);
        networkStateMachine.deviceStateChanged(device);
        return device.isMobilePrivateNetworkAccess();
    }

    private boolean revoke(String deviceId) {
        try {
            if (!getCertificates().contains(deviceId)) {
                log.info("Device {} has no certificates", deviceId);
                return true;
            }
        } catch (IOException e) {
            log.error("Could not get list of active certificates. Could not revoke certificate for {}", deviceId, e);
            return false;
        }

        boolean result = openVpnServerService.revokeClientCertificate(deviceId);

        if (result) {
            log.info("revoke of {} successfull.", deviceId);
        } else {
            log.error("revoke of {} failed.", deviceId);
        }

        return result;
    }

    private String decodeHeader(String header) throws UnsupportedEncodingException {
        if (header != null) {
            return URLDecoder.decode(header, "UTF-8");
        }

        return null;
    }

    private boolean setCertificate(String deviceId) {
        if (openVpnServerService.createClientCertificate(deviceId)) {
            log.info("setCertificates of {} successfull.", deviceId);
            return true;
        } else {
            log.error("setCertificates of {} failed.", deviceId);
            return false;
        }
    }

    private List<String> getCertificates() throws IOException {
        return new ArrayList<String>(openVpnServerService.getDeviceIdsWithCertificates());
    }
}
