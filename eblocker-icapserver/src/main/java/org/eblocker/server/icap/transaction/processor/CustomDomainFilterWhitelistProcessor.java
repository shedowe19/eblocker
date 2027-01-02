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
package org.eblocker.server.icap.transaction.processor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.registration.ProductFeature;
import org.eblocker.server.common.RequireFeature;
import org.eblocker.server.common.blacklist.DomainFilter;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.common.transaction.TransactionContext;
import org.eblocker.server.common.util.UrlUtils;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterPriority;
import org.eblocker.server.icap.filter.FilterResult;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.icap.service.CustomDomainFilterWhitelistService;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.icap.transaction.TransactionProcessor;

/**
 * Processor to set transactions decision to PASS if hostname belongs to a user's custom domain whitelist.
 */
@RequireFeature(ProductFeature.PRO)
@Singleton
public class CustomDomainFilterWhitelistProcessor implements TransactionProcessor {
    private final CustomFilter customFilter = new CustomFilter();

    private final CustomDomainFilterWhitelistService customDomainFilterWhitelistService;
    private final CentralDomainRuleService centralDomainRuleService;

    @Inject
    public CustomDomainFilterWhitelistProcessor(CustomDomainFilterWhitelistService customDomainFilterWhitelistService,
                                                CentralDomainRuleService centralDomainRuleService) {
        this.customDomainFilterWhitelistService = customDomainFilterWhitelistService;
        this.centralDomainRuleService = centralDomainRuleService;
    }

    @Override

    public boolean process(Transaction transaction) {
        Session session = transaction.getSession();
        if (session.isPatternFiltersEnabled()) {
            String hostname = UrlUtils.getHostname(transaction.getUrl());
            CentralDomainRuleService.ResolvedRule centralMatch = hostname != null && centralDomainRuleService != null
                    ? centralDomainRuleService.matchForSession(session.getDeviceId(), session.getUserId(), hostname)
                    : null;
            CentralDomainRule.Action centralAction = centralMatch != null ? centralMatch.action() : null;
            if (centralAction == CentralDomainRule.Action.BLOCK) {
                transaction.setDecision(Decision.BLOCK);
                transaction.setFilterResult(FilterResult.block(customFilter));
                return true;
            }
            if (centralAction == CentralDomainRule.Action.ALLOW) {
                transaction.setDecision(Decision.PASS);
                transaction.setFilterResult(FilterResult.pass(customFilter));
                String ruleId = centralMatch.id() != null
                        ? String.valueOf(centralMatch.id()) : centralMatch.domain();
                transaction.setAllowRule(new DeviceEventRule("central", ruleId, null,
                        centralMatch.domain(), null));
                transaction.setAllowRuleScope(centralMatch.scope() != null
                        ? centralMatch.scope().name() : null);
                return true;
            }
            DomainFilter<String> filter = customDomainFilterWhitelistService.getWhitelistFilter(session.getUserId());
            if (filter.isBlocked(hostname).isBlocked()) {
                transaction.setDecision(Decision.PASS);
                transaction.setFilterResult(FilterResult.pass(customFilter));
                Integer listId = null;
                String listName = null;
                try {
                    listId = filter.getListId();
                    listName = filter.getName();
                } catch (RuntimeException ignored) {
                    // provenance lookup is best-effort; the allow decision remains untouched
                }
                transaction.setAllowRule(new DeviceEventRule("whitelist", null, listId, listName, null));
                transaction.setAllowRuleScope(null);
            }
        }
        return true;
    }

    public class CustomFilter implements Filter {
        @Override
        public FilterResult filter(TransactionContext context) {
            throw new UnsupportedOperationException();
        }

        @Override
        public FilterPriority getPriority() {
            return null;
        }

        @Override
        public int getMatches() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getDefinition() {
            return "custom-ads-trackers";
        }

        @Override
        public String getDomain() {
            return null;
        }

        @Override
        public int compareTo(Filter o) {
            throw new UnsupportedOperationException();
        }
    }

}
