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

import javax.annotation.Nullable;

public class FilterDecision<T> {

    private final T domain;
    private final boolean blocked;
    @Nullable
    private final DomainFilter<?> filter;
    @Nullable
    private final String ruleType;
    @Nullable
    private final String ruleId;
    @Nullable
    private final String ruleScope;
    @Nullable
    private final String ruleName;

    public FilterDecision(T domain, boolean blocked, @Nullable DomainFilter<?> filter) {
        this(domain, blocked, filter, null, null, null, null);
    }

    public FilterDecision(T domain, boolean blocked, @Nullable DomainFilter<?> filter,
                          @Nullable String ruleType, @Nullable String ruleId, @Nullable String ruleScope) {
        this(domain, blocked, filter, ruleType, ruleId, ruleScope, null);
    }

    public FilterDecision(T domain, boolean blocked, @Nullable DomainFilter<?> filter,
                          @Nullable String ruleType, @Nullable String ruleId, @Nullable String ruleScope,
                          @Nullable String ruleName) {
        this.domain = domain;
        this.blocked = blocked;
        this.filter = filter;
        this.ruleType = ruleType;
        this.ruleId = ruleId;
        this.ruleScope = ruleScope;
        this.ruleName = ruleName;
    }

    public T getDomain() {
        return domain;
    }

    public boolean isBlocked() {
        return blocked;
    }

    @Nullable
    public DomainFilter<?> getFilter() {
        return filter;
    }

    @Nullable
    public String getRuleType() {
        return ruleType;
    }

    @Nullable
    public String getRuleId() {
        return ruleId;
    }

    @Nullable
    public String getRuleScope() {
        return ruleScope;
    }

    @Nullable
    public String getRuleName() {
        return ruleName;
    }
}

