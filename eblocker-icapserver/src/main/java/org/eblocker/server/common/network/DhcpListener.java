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
package org.eblocker.server.common.network;

import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.pubsub.Channels;
import org.eblocker.server.common.pubsub.PubSubService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;

public class DhcpListener {
    private static final Logger log = LoggerFactory.getLogger(DhcpListener.class);
    private static final Pattern HARDWARE_ADDRESS_PATTERN = Pattern.compile("[0-9a-fA-F]{12}");

    private final ConcurrentMap<String, Long> arpProbeCache;
    private final PubSubService pubSubService;
    private final NamingService namingService;

    @Inject
    public DhcpListener(@Named("arpProbeCache") ConcurrentMap<String, Long> arpProbeCache,
                        PubSubService pubSubService,
                        NamingService namingService) {
        this.arpProbeCache = arpProbeCache;
        this.pubSubService = pubSubService;
        this.namingService = namingService;
    }

    public DhcpListener(@Named("arpProbeCache") ConcurrentMap<String, Long> arpProbeCache,
                        PubSubService pubSubService) {
        this(arpProbeCache, pubSubService, null);
    }

    public void run() {
        pubSubService.subscribeAndLoop(Channels.DHCP_IN, message -> {
            if (message == null || message.trim().isEmpty()) {
                log.warn("Ignoring null or empty DHCP message");
                return;
            }
            String[] tokens = message.split("/", -1);
            if (tokens.length < 2 || tokens.length > 3 || !"1".equals(tokens[0])
                    || !HARDWARE_ADDRESS_PATTERN.matcher(tokens[1]).matches()) {
                log.warn("unexpected DHCP message of length {}", message.length());
                return;
            }

            String hardwareAddress = tokens[1].toLowerCase(Locale.ROOT);
            String deviceId = Device.ID_PREFIX + hardwareAddress;
            arpProbeCache.put(deviceId, System.currentTimeMillis());
            log.debug("detected dhcp discover / request for {}", deviceId);

            if (tokens.length == 3) {
                String hostname = HostnameSanitizer.decodeHexAndSanitize(tokens[2]);
                if (hostname == null) {
                    log.debug("ignoring invalid DHCP host name for {}", deviceId);
                } else if (namingService != null) {
                    namingService.onHostnameReceived(deviceId, hostname);
                }
            }
        });
    }

}
