package org.eblocker.server.common.blacklist;

import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.service.CentralDomainRuleService;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

/**
 * Wraps the local ad/tracker filter branch and applies central rules with higher precedence.
 * A central ALLOW bypasses local custom blacklists and ad/tracker lists. A central BLOCK
 * bypasses local custom whitelists and ad/tracker exceptions.
 */
public class CentralDomainRuleOverrideFilter implements DomainFilter<String> {

    private final DomainFilter<String> delegate;
    private final List<CentralDomainRuleService.ResolvedRule> rules;

    public CentralDomainRuleOverrideFilter(@Nonnull DomainFilter<String> delegate,
                                           @Nonnull List<CentralDomainRuleService.ResolvedRule> rules) {
        this.delegate = delegate;
        this.rules = rules;
    }

    @Nonnull
    @Override
    public FilterDecision<String> isBlocked(String domain) {
        CentralDomainRuleService.ResolvedRule match = CentralDomainRuleService.match(rules, domain);
        if (match != null && match.action() == CentralDomainRule.Action.BLOCK) {
            return new FilterDecision<>(domain, true, this, "central", match.domain(),
                    match.scope() != null ? match.scope().name() : null);
        }
        if (match != null && match.action() == CentralDomainRule.Action.ALLOW) {
            return new FilterDecision<>(domain, false, this, "central", match.domain(),
                    match.scope() != null ? match.scope().name() : null);
        }
        return delegate.isBlocked(domain);
    }

    @Nullable
    @Override
    public Integer getListId() {
        return null;
    }

    @Nonnull
    @Override
    public String getName() {
        return "(central-domain-rule-filter " + rules.size() + " rules over " + delegate.getName() + ")";
    }

    @Override
    public int getSize() {
        return delegate.getSize() + rules.size();
    }

    @Nonnull
    @Override
    public Stream<String> getDomains() {
        return Stream.concat(delegate.getDomains(),
                rules.stream().map(CentralDomainRuleService.ResolvedRule::domain));
    }

    @Nonnull
    @Override
    public List<DomainFilter<?>> getChildFilters() {
        return Collections.singletonList(delegate);
    }
}
