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
package org.eblocker.server.common.blacklist;

import com.google.inject.Inject;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.recorder.FilterDecisionEvent;
import org.eblocker.server.common.recorder.FilterDecisionRecorder;
import org.eblocker.server.common.service.DomainRecordingService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.http.service.DeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Implementation of a Squid ACL external helper.
 * See also: <a href="https://wiki.squid-cache.org/Features/AddonHelpers">AddonHelpers</a>
 */
@ChannelHandler.Sharable
public class RequestHandler extends SimpleChannelInboundHandler<String> {
    private static final Logger logger = LoggerFactory.getLogger(RequestHandler.class);

    private static final String ERR_MESSAGE = "ERR\n"; // In the context of ACLs this does not mean "error" but "no match"
    private static final String FAILURE_MESSAGE = "BH\n"; // This is a real error in the helper

    private final DomainBlockingService domainBlockingService;
    private final BlockedDomainLog blockedDomainLog;
    private final DeviceService deviceService;
    private final FilterStatisticsService filterStatisticsService;
    private final DomainRecordingService domainRecordingService;
    private final DeviceEventRecorder eventRecorder;
    private final FilterDecisionRecorder filterDecisionRecorder;

    private final AtomicInteger requestId = new AtomicInteger();

    @Inject
    public RequestHandler(BlockedDomainLog blockedDomainLog,
                          DomainBlockingService domainBlockingService,
                          DeviceService deviceService,
                          FilterStatisticsService filterStatisticsService,
                          DomainRecordingService domainRecordingService,
                          DeviceEventRecorder eventRecorder,
                          FilterDecisionRecorder filterDecisionRecorder) {
        this.domainBlockingService = domainBlockingService;
        this.blockedDomainLog = blockedDomainLog;
        this.deviceService = deviceService;
        this.filterStatisticsService = filterStatisticsService;
        this.domainRecordingService = domainRecordingService;
        this.eventRecorder = eventRecorder;
        this.filterDecisionRecorder = filterDecisionRecorder;
    }

    public RequestHandler(BlockedDomainLog blockedDomainLog,
                          DomainBlockingService domainBlockingService,
                          DeviceService deviceService,
                          FilterStatisticsService filterStatisticsService,
                          DomainRecordingService domainRecordingService,
                          DeviceEventRecorder eventRecorder) {
        this(blockedDomainLog, domainBlockingService, deviceService, filterStatisticsService,
                domainRecordingService, eventRecorder, null);
    }

    public RequestHandler(BlockedDomainLog blockedDomainLog,
                          DomainBlockingService domainBlockingService,
                          DeviceService deviceService,
                          FilterStatisticsService filterStatisticsService,
                          DomainRecordingService domainRecordingService) {
        this(blockedDomainLog, domainBlockingService, deviceService, filterStatisticsService,
                domainRecordingService, null, null);
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, String line) throws Exception {
        int id = requestId.getAndIncrement();
        if (logger.isDebugEnabled()) {
            logger.debug("id {} request {}", id, line);
        }

        String[] items = line.split(" ");

        if (items.length < 4) {
            throw new IOException("malformed request: " + line);
        }

        IpAddress clientIp = IpAddress.parse(items[0]);
        String proto = items[1];
        String requestedHost = items[2];
        String sslSni = items[3];

        String hostname;
        if ("http".equals(proto) || "dns".equals(proto)) {
            hostname = requestedHost;
        } else if (!"-".equals(sslSni)) {
            hostname = sslSni;
        } else {
            logger.debug("id {} no ssl host to check", id);
            ctx.writeAndFlush(ERR_MESSAGE);
            return;
        }

        Device device = deviceService.getDeviceByIp(clientIp);
        if (device == null) {
            ctx.writeAndFlush(ERR_MESSAGE);
            return;
        }

        DomainBlockingService.Decision decision = domainBlockingService.isBlocked(device, hostname);
        domainRecordingService.log(device, hostname, decision.isBlocked(), false);
        recordDecisionEvents(device, decision, hostname, proto);

        if (decision.isBlocked()) {
            ctx.writeAndFlush("OK message=" + toString(decision.getProfileId()) + "," + toString(decision.getListId()) + "," + decision.getDomain() + "," + device.getOperatingUser() + "," + toString(decision.getTarget()) + "\n");
            blockedDomainLog.addEntry(device.getId(), decision.getDomain(), decision.getListId());
            if ("http".equals(proto) || "-".equals(proto)) {
                filterStatisticsService.countQuery("pattern", clientIp);
                filterStatisticsService.countBlocked("pattern", clientIp, String.valueOf(decision.getListId()));
            }
        } else {
            ctx.writeAndFlush(ERR_MESSAGE);
            return;
        }

        logger.debug("id {} device {} user {} profile {} hostname {} blocked {}", id, device, device.getOperatingUser(), decision.getProfileId(), hostname, decision.isBlocked());
    }

    private void recordDecisionEvents(Device device, DomainBlockingService.Decision decision,
                                      String hostname, String proto) {
        if (device == null) {
            return;
        }
        String domain = decision != null && decision.getDomain() != null ? decision.getDomain() : hostname;
        String layer = "dns".equals(proto) ? FilterDecisionEvent.LAYER_DNS : FilterDecisionEvent.LAYER_ACL;
        if (eventRecorder != null) {
            try {
                eventRecorder.recordDnsQuery(device.getId(), domain, null, "request-handler");
                if (decision != null) {
                    String ruleType = decision.getRuleType();
                    if (ruleType == null) {
                        ruleType = decision.isBlocked() ? "list" : "none";
                    }
                    // For list decisions the stored ruleId is the matched list entry (the target
                    // hostname), never the redirect/access-denied IP in decision.getTarget().
                    String ruleId = "list".equals(ruleType) ? null : decision.getRuleId();
                    eventRecorder.recordFilterDecision(device.getId(), domain,
                            decision.isBlocked() ? "blocked" : "allowed", ruleType, ruleId,
                            decision.getListId(), decision.getRuleName(), decision.getProfileId(),
                            decision.getTarget(), "request-handler");
                    if (decision.isBlocked()) {
                        eventRecorder.recordAbort(device.getId(), domain, "blocked", "request-handler");
                    }
                }
            } catch (RuntimeException e) {
                logger.warn("Device event recorder hook failed in request handler ({})",
                        e.getClass().getSimpleName());
            }
        }
        if (filterDecisionRecorder != null && decision != null && device.isDomainRecordingEnabled()) {
            try {
                String ruleType = decision.getRuleType();
                if (ruleType == null) {
                    ruleType = decision.isBlocked() ? "list" : "none";
                }
                String ruleId = "list".equals(ruleType) ? null : decision.getRuleId();
                DeviceEventRule rule = new DeviceEventRule(ruleType, ruleId, decision.getListId(),
                        decision.getRuleName(), decision.getProfileId());
                filterDecisionRecorder.recordDecision(device.getId(), domain, layer,
                        decision.isBlocked() ? "blocked" : "allowed", rule, decision.getRuleScope(),
                        "request-handler");
            } catch (RuntimeException e) {
                logger.warn("Filter decision recorder hook failed in request handler ({})",
                        e.getClass().getSimpleName());
            }
        }
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        logger.warn("exception while processing requests", cause);
        ctx.writeAndFlush(FAILURE_MESSAGE);
    }

    private String toString(Object o) {
        return Objects.toString(o, "");
    }
}
