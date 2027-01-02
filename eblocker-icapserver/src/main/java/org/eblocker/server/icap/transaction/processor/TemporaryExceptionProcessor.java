package org.eblocker.server.icap.transaction.processor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.diagnostics.TemporaryExceptionService;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.common.util.UrlUtils;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterResult;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.icap.transaction.TransactionProcessor;

/**
 * Evaluates an active bounded temporary exception for the transaction's
 * device and target before the normal pattern/HTTPS filter decisions. It only
 * sets the in-memory transaction decision to PASS for the run's device and
 * exact target; it never edits lists, profiles, rules or whitelists and
 * leaves no persistent change. Malware/BPJM filters run before this processor
 * and are intentionally not overridden.
 */
@Singleton
public class TemporaryExceptionProcessor implements TransactionProcessor {

    private final TemporaryExceptionService temporaryExceptionService;
    private final Filter exceptionFilter = new TemporaryExceptionFilter();

    @Inject
    public TemporaryExceptionProcessor(TemporaryExceptionService temporaryExceptionService) {
        this.temporaryExceptionService = temporaryExceptionService;
    }

    @Override
    public boolean process(Transaction transaction) {
        if (transaction == null || temporaryExceptionService == null
                || Decision.PASS.equals(transaction.getDecision())) {
            return true;
        }
        Session session = transaction.getSession();
        if (session == null || session.getDeviceId() == null) {
            return true;
        }
        String domain = UrlUtils.getHostname(transaction.getUrl());
        if (domain == null || domain.isBlank()) {
            domain = transaction.getDomain();
        }
        TemporaryExceptionService.ActiveException exception = domain != null
                ? temporaryExceptionService.findExempt(session.getDeviceId(), domain) : null;
        if (exception != null) {
            transaction.setDecision(Decision.PASS);
            transaction.setFilterResult(FilterResult.pass(exceptionFilter));
            transaction.setAllowRule(new DeviceEventRule("exception", exception.getExceptionId(),
                    null, null, null));
            transaction.setAllowRuleScope(null);
        }
        return true;
    }

    private static final class TemporaryExceptionFilter implements Filter {
        @Override
        public FilterResult filter(org.eblocker.server.common.transaction.TransactionContext context) {
            throw new UnsupportedOperationException();
        }

        @Override
        public org.eblocker.server.icap.filter.FilterPriority getPriority() {
            return null;
        }

        @Override
        public int getMatches() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getDefinition() {
            return "temporary-exception";
        }

        @Override
        public String getDomain() {
            return null;
        }

        @Override
        public int compareTo(Filter o) {
            return 0;
        }
    }
}
