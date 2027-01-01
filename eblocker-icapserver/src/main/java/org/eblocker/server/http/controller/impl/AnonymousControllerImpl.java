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

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.tor.TorStatusResponse;
import org.eblocker.server.common.tor.TorStatusService;
import org.eblocker.server.common.tor.TorStrictModeService;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.page.PageContextStore;
import org.eblocker.server.common.service.FeatureServicePublisher;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.http.controller.AnonymousController;
import org.eblocker.server.http.server.SessionContextController;
import org.eblocker.server.http.service.AnonymousService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Provides access to anonymous configuration
 */
public class AnonymousControllerImpl extends SessionContextController implements AnonymousController {

    private static final Logger log = LoggerFactory.getLogger(AnonymousControllerImpl.class);
    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
    public static final String ERROR_STRICT_INVALID_REQUEST = "adminconsole.tor.strict.error.invalidRequest";
    public static final String ERROR_STRICT_CONFIRMATION_REQUIRED = "adminconsole.tor.strict.error.confirmationRequired";
    public static final String ERROR_STRICT_NOT_ROUTED = "adminconsole.tor.strict.error.notRouted";
    public static final String ERROR_STRICT_DEVICE_DISABLED = "adminconsole.tor.strict.error.deviceDisabled";
    public static final String ERROR_STRICT_DEVICE_NOT_FOUND = "adminconsole.tor.strict.error.deviceNotFound";
    public static final String ERROR_STRICT_REQUEST_TOO_LARGE = "adminconsole.tor.strict.error.requestTooLarge";
    private static final int MAX_STRICT_BODY_BYTES = 64 * 1024;

    private final TorController torControl;
    private final DeviceService deviceService;
    private final FeatureServicePublisher featureService;
    private final AnonymousService anonymousService;
    private final TorStrictModeService strictModeService;
    private final TorStatusService torStatusService;

    public AnonymousControllerImpl(SessionStore sessionStore, PageContextStore pageContextStore,
                                   DeviceService deviceService,
                                   TorController torControl,
                                   FeatureServicePublisher featureService,
                                   AnonymousService anonymousService) {
        this(sessionStore, pageContextStore, deviceService, torControl, featureService, anonymousService, null, null);
    }

    @Inject
    public AnonymousControllerImpl(SessionStore sessionStore, PageContextStore pageContextStore,
                                   DeviceService deviceService,
                                   TorController torControl,
                                   FeatureServicePublisher featureService,
                                   AnonymousService anonymousService,
                                   TorStrictModeService strictModeService,
                                   TorStatusService torStatusService) {
        super(sessionStore, pageContextStore);
        this.torControl = torControl;
        this.deviceService = deviceService;
        this.featureService = featureService;
        this.anonymousService = anonymousService;
        this.strictModeService = strictModeService;
        this.torStatusService = torStatusService;
    }

    @Override
    public Object setTorStrictMode(Request request, Response response) {
        if (strictModeService == null) {
            throw new IllegalStateException("Tor strict mode service unavailable");
        }
        String deviceId = request != null ? request.getHeader("deviceId") : null;
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new BadRequestException(ERROR_STRICT_INVALID_REQUEST);
        }
        JsonNode body = readStrictJsonObject(request);
        Iterator<String> names = body.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!"enabled".equals(name) && !"confirm".equals(name)) {
                throw new BadRequestException(ERROR_STRICT_INVALID_REQUEST);
            }
        }
        JsonNode enabledNode = body.get("enabled");
        if (enabledNode == null || !enabledNode.isBoolean()) {
            throw new BadRequestException(ERROR_STRICT_INVALID_REQUEST);
        }
        boolean enabled = enabledNode.booleanValue();
        boolean confirm = false;
        if (body.has("confirm")) {
            JsonNode confirmNode = body.get("confirm");
            if (confirmNode == null || !confirmNode.isBoolean()) {
                throw new BadRequestException(ERROR_STRICT_INVALID_REQUEST);
            }
            confirm = confirmNode.booleanValue();
        }
        Device device = deviceService.getDeviceById(deviceId);
        if (device == null) {
            throw new NotFoundException(ERROR_STRICT_DEVICE_NOT_FOUND);
        }
        if (enabled) {
            if (!confirm) {
                throw new BadRequestException(ERROR_STRICT_CONFIRMATION_REQUIRED);
            }
            if (!device.isEnabled()) {
                throw new BadRequestException(ERROR_STRICT_DEVICE_DISABLED);
            }
            if (!device.isUseAnonymizationService() || !device.isRoutedThroughTor()) {
                throw new BadRequestException(ERROR_STRICT_NOT_ROUTED);
            }
        }
        strictModeService.setStrictMode(device, enabled);
        AUDIT.info("event=tor_strict_set deviceId={} enabled={}", deviceId, enabled);
        if (torStatusService != null) {
            torStatusService.invalidate(deviceId);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("device", device);
        if (torStatusService != null) {
            TorStatusResponse status = torStatusService.getStatus(deviceId);
            result.put("strictMode", status.strictMode);
        }
        return result;
    }

    private JsonNode readStrictJsonObject(Request request) {
        if (request == null) {
            throw new BadRequestException(ERROR_STRICT_INVALID_REQUEST);
        }
        if (request.getBody() != null && request.getBody().readableBytes() > MAX_STRICT_BODY_BYTES) {
            throw new ServiceException(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, ERROR_STRICT_REQUEST_TOO_LARGE);
        }
        byte[] bytes = request.getBodyAsBytes();
        if (bytes == null || bytes.length == 0) {
            throw new BadRequestException(ERROR_STRICT_INVALID_REQUEST);
        }
        try {
            ObjectMapper mapper = request.getSerializer() != null
                    ? request.getSerializer().getMapper() : new ObjectMapper();
            JsonNode node;
            try (JsonParser parser = mapper.getFactory().createParser(bytes)) {
                parser.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
                node = mapper.readTree(parser);
                if (parser.nextToken() != null) {
                    throw new BadRequestException(ERROR_STRICT_INVALID_REQUEST);
                }
            }
            if (node == null || !node.isObject()) {
                throw new BadRequestException(ERROR_STRICT_INVALID_REQUEST);
            }
            return node;
        } catch (BadRequestException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BadRequestException(ERROR_STRICT_INVALID_REQUEST, e);
        }
    }

    @Override
    public Object getConfig(Request request, Response response) {
        Session session = getSession(request);
        Device device = deviceService.getDeviceById(session.getDeviceId());
        return getDeviceConfig(device);
    }

    @Override
    public Object getConfigById(Request request, Response response) {
        String deviceId = request.getHeader("deviceId");
        Device device = deviceService.getDeviceById(deviceId);
        return getDeviceConfig(device);
    }

    private Object getDeviceConfig(Device device) {
        Map<String, Boolean> result = new HashMap<>();
        if (device != null) {
            boolean routedThroughTor = device.isUseAnonymizationService() && device.isRoutedThroughTor();
            log.info("Device with IPs: {} is routed through Tor: {}", device.getIpAddresses(), routedThroughTor);
            result.put("sessionUseTor", routedThroughTor);
            return result;
        }
        return null;
    }

    @Override
    public Object putConfig(Request request, Response response) {
        @SuppressWarnings("unchecked")
        Map<String, Boolean> config = request.getBodyAs(Map.class);

        Session session = getSession(request);
        boolean useTor = config.get("sessionUseTor");

        Device device = deviceService.getDeviceById(session.getDeviceId());

        if (useTor) {//all sessions of this device are using Tor
            anonymousService.enableTor(device);
            log.info("Device with IP {} will now be routed through Tor...", session.getIp());
        } else {//sessions of this device not using Tor (anymore)
            anonymousService.disableTor(device);
            log.info("Device with IP {} will now NOT be routed through Tor...", session.getIp());
        }
        return config;
    }

    @Override
    public Object putConfigById(Request request, Response response) {
        @SuppressWarnings("unchecked")
        Map<String, Boolean> config = request.getBodyAs(Map.class);
        String deviceId = request.getHeader("deviceId");
        Device device = deviceService.getDeviceById(deviceId);
        boolean useTor = config.get("sessionUseTor");

        if (useTor) {//all sessions of this device are using Tor
            anonymousService.enableTor(device);
            log.info("Device with IP {} will now be routed through Tor...", device.getIpAddresses());
        } else {//sessions of this device not using Tor (anymore)
            anonymousService.disableTor(device);
            log.info("Device with IP {} will now NOT be routed through Tor...", device.getIpAddresses());
        }
        return config;
    }

    @Override
    public void getNewTorIdentity(Request req, Response resp) {
        log.info("Tor is getting a new identity...");
        torControl.getNewIdentity();
    }

    @Override
    public Object getTorCountries(Request req, Response resp) {
        return torControl.getCountryList();
    }

    @Override
    public void setTorExitNodeCountries(Request req, Response resp) {
        Set<String> countries = req.getBodyAs(HashSet.class);
        log.debug("Selected Tor exit node countries:");

        for (String country : countries) {
            log.debug("{}", country);
        }
        torControl.setAllowedExitNodesCountries(countries);
    }

    @Override
    public Object getCurrentTorExitNodeCountries(Request req, Response resp) {
        return torControl.getCurrentExitNodeCountries();
    }

    @Override
    public void setWebRTCBlockingState(Request request, Response response) {
        Map<String, Boolean> map = request.getBodyAs(Map.class);
        boolean webRTCEnabled = map.get("webRTCBlockEnabled");
        featureService.setWebRTCBlockingState(webRTCEnabled);
        log.info("Set WebRTC state: {}", webRTCEnabled);
    }

    @Override
    public boolean isWebRTCBlockingEnabled(Request request, Response response) {
        return featureService.getWebRTCBlockingState();
    }

    @Override
    public void setHTTPRefererRemovingState(Request request, Response response) {
        Map<String, Boolean> map = request.getBodyAs(Map.class);
        boolean status = map.get("httpRemovingEnabled");
        featureService.setHTTPRefererRemovingState(status);
    }

    @Override
    public boolean isHTTPRefererRemovingEnabled(Request request, Response response) {
        return featureService.getHTTPRefererRemovingState();
    }

    @Override
    public boolean getGoogleCaptivePortalRedirectState(Request req, Response resp) {
        return featureService.getGoogleCaptivePortalRedirectorState();
    }

    @Override
    public void setGoogleCaptivePortalRedirectState(Request req, Response resp) {
        Map<String, Boolean> map = req.getBodyAs(Map.class);
        boolean state = map.get("captivePortalResponderEnabled");
        log.info("Set GoogleCaptivePortalRedirector state: {}", state);
        featureService.setGoogleCaptivePortalRedirectorState(state);
    }

    @Override
    public boolean getDntHeaderState(Request request, Response response) {
        return featureService.getDntHeaderState();
    }

    @Override
    public void setDntHeaderState(Request request, Response response) {
        Map<String, Boolean> map = request.getBodyAs(Map.class);
        boolean state = map.get("dntHeaderEnabled");
        log.info("Set DNTHeader state: {}", state);
        featureService.setDntHeaderState(state);
    }

}
