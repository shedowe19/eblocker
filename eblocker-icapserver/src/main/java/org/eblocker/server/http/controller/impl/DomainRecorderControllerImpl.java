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
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DeviceRecording;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.recorder.DeviceEventSanitizer;
import org.eblocker.server.common.recorder.FilterDecisionEvent;
import org.eblocker.server.common.recorder.RecordedDomainCounter;
import org.eblocker.server.common.statistics.DecisionQueryService;
import org.eblocker.server.common.statistics.FirewallDecisionsResponse;
import org.eblocker.server.common.statistics.StatisticsQueryValidator;
import org.eblocker.server.http.controller.DomainRecorderController;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

public class DomainRecorderControllerImpl implements DomainRecorderController {
    private static final Logger LOG = LoggerFactory.getLogger(DomainRecorderControllerImpl.class);
    private final DomainRequestRecorder domainRequestRecorder;
    private final DeviceService deviceService;
    private final DecisionQueryService decisionQueryService;

    public DomainRecorderControllerImpl(DomainRequestRecorder domainRequestRecorder) {
        this(domainRequestRecorder, null, null);
    }

    public DomainRecorderControllerImpl(DomainRequestRecorder domainRequestRecorder, DeviceService deviceService) {
        this(domainRequestRecorder, deviceService, null);
    }

    @Inject
    public DomainRecorderControllerImpl(DomainRequestRecorder domainRequestRecorder, DeviceService deviceService,
                                        DecisionQueryService decisionQueryService) {
        this.domainRequestRecorder = domainRequestRecorder;
        this.deviceService = deviceService;
        this.decisionQueryService = decisionQueryService;
    }

    @Override
    public DeviceRecording getAdminRecording(Request request, Response response) {
        String deviceId = request.getHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY);
        if (deviceId == null) {
            deviceId = request.getHeader("deviceId");
        }
        if (deviceId == null) {
            throw new NotFoundException("Could not find required parameter 'deviceId' in request");
        }
        Device device = deviceService != null ? deviceService.getDeviceById(deviceId) : null;
        if (deviceService != null && device == null) {
            throw new NotFoundException("Device " + deviceId + " not found");
        }
        return new DeviceRecording(
                deviceId,
                device == null || device.isDomainRecordingEnabled(),
                domainRequestRecorder.getRecordingStart(deviceId),
                domainRequestRecorder.getRecordingEnd(deviceId),
                domainRequestRecorder.getRecordedDomainRequests(deviceId)
        );
    }

    @Override
    public Map<String, RecordedDomainCounter> getRecordedDomains(Request request, Response response) {
        return domainRequestRecorder.getDashboardRequests(getDeviceId(request));
    }

    @Override
    public void resetRecording(Request request, Response response) {
        domainRequestRecorder.resetRecording(getDeviceId(request));
    }

    @Override
    public FirewallDecisionsResponse getDeviceDecisions(Request request, Response response) {
        if (response != null) {
            response.setHeader("Cache-Control", "no-store");
        }
        String deviceId = request.getHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY);
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new NotFoundException("Could not find required parameter 'deviceId' in request");
        }
        String trimmed = deviceId.trim();
        if (DeviceEventSanitizer.token(trimmed, FilterDecisionEvent.MAX_DEVICE_ID_LENGTH) == null) {
            throw new BadRequestException(StatisticsQueryValidator.ERROR_INVALID_REQUEST);
        }
        Device device = deviceService != null ? deviceService.getDeviceById(trimmed) : null;
        if (device == null) {
            throw new NotFoundException("Device not found");
        }
        Map<String, String> query = StatisticsQueryValidator.validate(request,
                StatisticsQueryValidator.DEVICE_DECISION_QUERY_KEYS);
        if (decisionQueryService == null) {
            throw new IllegalStateException("Decision query service unavailable");
        }
        return decisionQueryService.queryForDevice(trimmed, query);
    }

    private String getDeviceId(Request request) {
        String deviceId = request.getHeader(DashboardAuthorizationProcessor.DEVICE_ID_KEY);
        if (deviceId == null) {
            throw new NotFoundException("Could not find required parameter 'deviceId' in request");
        }
        return deviceId;
    }
}
