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
package org.eblocker.server.icap.transaction.processor.filter;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.blacklist.BlockedDomainLog;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.WhiteListConfig;
import org.eblocker.server.common.data.parentalcontrol.Category;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.recorder.FilterDecisionEvent;
import org.eblocker.server.common.recorder.FilterDecisionRecorder;
import org.eblocker.server.common.service.DomainRecordingService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.util.UrlUtils;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.icap.filter.AbstractFilter;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterResult;
import org.eblocker.server.icap.transaction.Transaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Singleton
public class PatternBlockerUtils {
    private static final Logger logger = LoggerFactory.getLogger(PatternBlockerUtils.class);

    private final DeviceService deviceService;
    private final BlockedDomainLog blockedDomainLog;
    private final FilterStatisticsService filterStatisticsService;
    private final DomainRecordingService domainRecordingService;
    private final FilterManager filterManager;
    private final UserService userService;
    private final DeviceEventRecorder eventRecorder;
    private final FilterDecisionRecorder filterDecisionRecorder;
    private final boolean ignoreFirstParty;

    @Inject
    public PatternBlockerUtils(@Named("filter.stats.ignore.first.party") boolean ignoreFirstParty,
                               DeviceService deviceService,
                               BlockedDomainLog blockedDomainLog,
                               FilterStatisticsService filterStatisticsService,
                               DomainRecordingService domainRecordingService,
                               FilterManager filterManager,
                               UserService userService,
                               DeviceEventRecorder eventRecorder,
                               FilterDecisionRecorder filterDecisionRecorder) {
        this.ignoreFirstParty = ignoreFirstParty;
        this.deviceService = deviceService;
        this.blockedDomainLog = blockedDomainLog;
        this.filterStatisticsService = filterStatisticsService;
        this.domainRecordingService = domainRecordingService;
        this.filterManager = filterManager;
        this.userService = userService;
        this.eventRecorder = eventRecorder;
        this.filterDecisionRecorder = filterDecisionRecorder;
    }

    public PatternBlockerUtils(boolean ignoreFirstParty,
                               DeviceService deviceService,
                               BlockedDomainLog blockedDomainLog,
                               FilterStatisticsService filterStatisticsService,
                               DomainRecordingService domainRecordingService,
                               FilterManager filterManager,
                               UserService userService,
                               DeviceEventRecorder eventRecorder) {
        this(ignoreFirstParty, deviceService, blockedDomainLog, filterStatisticsService,
                domainRecordingService, filterManager, userService, eventRecorder, null);
    }

    /** Backwards-compatible constructor without event metadata providers. */
    public PatternBlockerUtils(boolean ignoreFirstParty,
                               DeviceService deviceService,
                               BlockedDomainLog blockedDomainLog,
                               FilterStatisticsService filterStatisticsService,
                               DomainRecordingService domainRecordingService) {
        this(ignoreFirstParty, deviceService, blockedDomainLog, filterStatisticsService,
                domainRecordingService, null, null, null);
    }

    /** Convenience constructor for tests that only need the event recorder hook. */
    public PatternBlockerUtils(boolean ignoreFirstParty,
                               DeviceService deviceService,
                               BlockedDomainLog blockedDomainLog,
                               FilterStatisticsService filterStatisticsService,
                               DomainRecordingService domainRecordingService,
                               DeviceEventRecorder eventRecorder) {
        this(ignoreFirstParty, deviceService, blockedDomainLog, filterStatisticsService,
                domainRecordingService, null, null, eventRecorder);
    }

    public void countBlockedDomain(Category category, FilterResult filterResult, Session session, Transaction transaction) {
        Device device = deviceService.getDeviceById(session.getDeviceId());
        String domain = getDomain(filterResult, transaction);
        String hostname = UrlUtils.getHostname(transaction.getUrl());
        filterStatisticsService.countBlocked("pattern", transaction.getOriginalClientIP(), category.name());
        if (transaction.isThirdParty() || !ignoreFirstParty) {
            blockedDomainLog.addEntry(device.getId(), domain, category);
        }
        domainRecordingService.log(device, hostname, true, true);
        recordDecision(device, domain, hostname != null ? hostname : domain, "blocked",
                filterResult, true, transaction);
    }

    public void countPassedDomain(Session session, Transaction transaction) {
        Device device = deviceService.getDeviceById(session.getDeviceId());
        String hostname = UrlUtils.getHostname(transaction.getUrl());
        domainRecordingService.log(device, hostname, false, true);
        recordDecision(device, hostname, hostname, "allowed", null, false, transaction);
    }

    private void recordDecision(Device device, String domain, String targetHostname, String decision,
                                FilterResult filterResult, boolean blocked, Transaction transaction) {
        if (device == null) {
            return;
        }
        boolean captureRun = false;
        if (eventRecorder != null) {
            try {
                captureRun = eventRecorder.isCapturingDevice(device.getId());
            } catch (RuntimeException e) {
                logger.warn("Device event recorder hook failed in pattern blocker ({})",
                        e.getClass().getSimpleName());
            }
        }
        boolean capturePersistent = filterDecisionRecorder != null && device.isDomainRecordingEnabled();
        if (!captureRun && !capturePersistent) {
            return;
        }
        Filter decider = filterResult != null ? filterResult.getDecider() : null;
        String ruleId = decider != null ? decider.getDefinition() : null;
        Integer listId = null;
        String listName = null;
        try {
            if (decider != null) {
                if (decider instanceof AbstractFilter) {
                    int sourceId = ((AbstractFilter) decider).getSourceId();
                    if (sourceId >= 0) {
                        listId = sourceId;
                    }
                }
                if (filterManager != null) {
                    listName = filterManager.getSourceName(decider);
                }
            }
        } catch (RuntimeException e) {
            logger.warn("Pattern blocker provenance lookup failed ({})",
                    e.getClass().getSimpleName());
        }
        Integer profileId = resolveProfileId(device);
        if (captureRun) {
            try {
                // Keep the run-scoped #99 event payload unchanged (passed events keep type "pattern").
                eventRecorder.recordFilterDecision(device.getId(), domain, decision, "pattern", ruleId,
                        listId, listName, profileId, null, "pattern");
                if (blocked) {
                    eventRecorder.recordAbort(device.getId(), domain, "blocked", "pattern");
                }
            } catch (RuntimeException e) {
                logger.warn("Device event recorder hook failed in pattern blocker ({})",
                        e.getClass().getSimpleName());
            }
        }
        if (capturePersistent) {
            try {
                DeviceEventRule rule;
                String ruleScope = null;
                if (blocked) {
                    rule = new DeviceEventRule("pattern", ruleId, listId, listName, profileId);
                } else {
                    DeviceEventRule allowRule = resolveAllowRule(transaction);
                    ruleScope = resolveAllowRuleScope(transaction);
                    if (allowRule != null) {
                        rule = new DeviceEventRule(allowRule.getType(), allowRule.getRuleId(),
                                allowRule.getListId(), allowRule.getListName(),
                                allowRule.getProfileId() != null ? allowRule.getProfileId() : profileId);
                    } else {
                        rule = new DeviceEventRule("none", null, null, null, profileId);
                    }
                }
                filterDecisionRecorder.recordDecision(device.getId(),
                        targetHostname != null ? targetHostname : domain,
                        FilterDecisionEvent.LAYER_PATTERN, blocked ? "blocked" : "allowed",
                        rule, ruleScope, "pattern");
            } catch (RuntimeException e) {
                logger.warn("Filter decision recorder hook failed in pattern blocker ({})",
                        e.getClass().getSimpleName());
            }
        }
    }

    private DeviceEventRule resolveAllowRule(Transaction transaction) {
        if (transaction == null) {
            return null;
        }
        DeviceEventRule explicit = transaction.getAllowRule();
        if (explicit != null) {
            return explicit;
        }
        FilterResult filterResult = transaction.getFilterResult();
        Filter decider = filterResult != null ? filterResult.getDecider() : null;
        String definition = decider != null ? decider.getDefinition() : null;
        if ("temporary-exception".equals(definition)) {
            return new DeviceEventRule("exception", null, null, null, null);
        }
        if ("custom-ads-trackers".equals(definition) || "custom-whitelist".equals(definition)) {
            return new DeviceEventRule("whitelist", null, null, null, null);
        }
        PageContext pageContext = transaction.getPageContext();
        if (pageContext != null) {
            try {
                WhiteListConfig whiteListConfig = pageContext.getWhiteListConfig();
                if (whiteListConfig != null && (whiteListConfig.isAds() || whiteListConfig.isTrackers())) {
                    return new DeviceEventRule("whitelist", null, null, null, null);
                }
            } catch (RuntimeException ignored) {
                // context lookup is best-effort; unknown provenance stays honest none
            }
        }
        return null;
    }

    private String resolveAllowRuleScope(Transaction transaction) {
        if (transaction == null) {
            return null;
        }
        try {
            return transaction.getAllowRuleScope();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Integer resolveProfileId(Device device) {
        if (userService == null || device == null) {
            return null;
        }
        try {
            UserModule user = userService.getUserById(device.getOperatingUser());
            return user != null ? user.getAssociatedProfileId() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String getDomain(FilterResult filterResult, Transaction transaction) {
        String domain = filterResult.getDecider().getDomain();
        return domain != null ? domain : UrlUtils.getHostname(transaction.getUrl());
    }

}
