package org.eblocker.server.common.diagnostics;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.blacklist.DomainFilter;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.http.service.SslExceptionService;
import org.eblocker.server.icap.filter.Category;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterStore;
import org.eblocker.server.icap.filter.FilterStoreConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Shared read-time verification/resolution of stored rule/list references
 * against the current live configuration. Used by the #99 device analysis
 * service (keeps its map contract) and by the #97 decision query API.
 *
 * <p>Resolution never rewrites history: it reports the current state
 * ({@code active}, disabled/not loaded/removed, indexed pattern lists as
 * {@code not_verifiable_indexed}, lookup failures) rather than guessing what
 * the rule looked like at decision time.</p>
 */
@Singleton
public class RuleReferenceResolver {

    public static final String KEY_LIST_REMOVED = "adminconsole.diagnostics.deviceAnalysis.listRemoved";
    public static final String KEY_RULE_REMOVED = "adminconsole.diagnostics.deviceAnalysis.ruleRemoved";

    public static final String STATE_ACTIVE = "active";
    public static final String STATE_LIST_DISABLED = "list_disabled";
    public static final String STATE_LIST_NOT_LOADED = "list_not_loaded";
    public static final String STATE_LIST_REMOVED = "list_removed";
    public static final String STATE_RULE_REMOVED = "rule_removed";
    public static final String STATE_NOT_VERIFIABLE = "not_verifiable";
    public static final String STATE_NOT_VERIFIABLE_INDEXED = "not_verifiable_indexed";
    public static final String STATE_NO_RULE = "no_rule";
    public static final String STATE_LOOKUP_FAILED = "lookup_failed";

    private static final Logger log = LoggerFactory.getLogger(RuleReferenceResolver.class);

    private final FilterManager filterManager;
    private final DomainBlacklistService domainBlacklistService;
    private final CentralDomainRuleService centralDomainRuleService;
    private final TemporaryExceptionService temporaryExceptionService;
    private final SslExceptionService sslExceptionService;

    @Inject
    public RuleReferenceResolver(FilterManager filterManager,
                                 DomainBlacklistService domainBlacklistService,
                                 CentralDomainRuleService centralDomainRuleService,
                                 TemporaryExceptionService temporaryExceptionService,
                                 SslExceptionService sslExceptionService) {
        this.filterManager = filterManager;
        this.domainBlacklistService = domainBlacklistService;
        this.centralDomainRuleService = centralDomainRuleService;
        this.temporaryExceptionService = temporaryExceptionService;
        this.sslExceptionService = sslExceptionService;
    }

    public RuleReferenceResolver(FilterManager filterManager, DomainBlacklistService domainBlacklistService) {
        this(filterManager, domainBlacklistService, null, null, null);
    }

    public static final class RuleResolution {
        public final String type;
        public final String ruleId;
        public final Integer listId;
        public final Integer profileId;
        public final String listName;
        public final String listNameSource;
        public final Boolean listExists;
        public final Boolean listEnabled;
        public final Boolean listLoaded;
        public final Boolean ruleExists;
        public final String ruleVerification;
        public final boolean removed;
        public final String removedKind;

        public RuleResolution(String type, String ruleId, Integer listId, Integer profileId,
                              String listName, String listNameSource, Boolean listExists,
                              Boolean listEnabled, Boolean listLoaded, Boolean ruleExists,
                              String ruleVerification, boolean removed, String removedKind) {
            this.type = type;
            this.ruleId = ruleId;
            this.listId = listId;
            this.profileId = profileId;
            this.listName = listName;
            this.listNameSource = listNameSource;
            this.listExists = listExists;
            this.listEnabled = listEnabled;
            this.listLoaded = listLoaded;
            this.ruleExists = ruleExists;
            this.ruleVerification = ruleVerification;
            this.removed = removed;
            this.removedKind = removedKind;
        }

        /**
         * Map contract consumed by #99 DeviceAnalysisService.resolveRule.
         */
        public Map<String, Object> toMap() {
            Map<String, Object> resolution = new LinkedHashMap<>();
            resolution.put("type", type);
            resolution.put("ruleId", ruleId);
            resolution.put("listId", listId);
            resolution.put("profileId", profileId);
            resolution.put("listName", listName);
            resolution.put("listNameSource", listNameSource);
            resolution.put("listExists", listExists);
            resolution.put("listEnabled", listEnabled);
            resolution.put("listLoaded", listLoaded);
            resolution.put("ruleExists", ruleExists);
            resolution.put("ruleVerification", ruleVerification);
            resolution.put("removed", removed);
            if (removed) {
                resolution.put("removedKind", removedKind);
                resolution.put("removedLabelKey", "rule".equals(removedKind) ? KEY_RULE_REMOVED : KEY_LIST_REMOVED);
            }
            return resolution;
        }

        public String ruleState() {
            if (type == null || "none".equalsIgnoreCase(type) || "no_rule".equals(ruleVerification)) {
                return STATE_NO_RULE;
            }
            if ("lookup_failed".equals(ruleVerification)) {
                return STATE_LOOKUP_FAILED;
            }
            if (removed) {
                return "list".equals(removedKind) ? STATE_LIST_REMOVED : STATE_RULE_REMOVED;
            }
            if ("list_disabled".equals(ruleVerification)) {
                return STATE_LIST_DISABLED;
            }
            if ("list_not_loaded".equals(ruleVerification)) {
                return STATE_LIST_NOT_LOADED;
            }
            if ("not_verifiable_indexed".equals(ruleVerification)) {
                return STATE_NOT_VERIFIABLE_INDEXED;
            }
            if ("verified_present".equals(ruleVerification)) {
                return STATE_ACTIVE;
            }
            if ("verified_absent".equals(ruleVerification)) {
                return STATE_RULE_REMOVED;
            }
            if (("list".equalsIgnoreCase(type) || "whitelist".equalsIgnoreCase(type))
                    && "not_verifiable".equals(ruleVerification)
                    && Boolean.TRUE.equals(listExists)) {
                return STATE_ACTIVE;
            }
            return STATE_NOT_VERIFIABLE;
        }
    }

    public RuleResolution resolve(DeviceEventRule rule) {
        return resolve(rule, null);
    }

    public RuleResolution resolve(DeviceEventRule rule, String ruleScope) {
        if (rule == null) {
            return null;
        }
        String type = rule.getType() != null ? rule.getType().toLowerCase(Locale.ROOT) : "";
        String resolvedName = null;
        String source = null;
        Boolean listExists = null;
        Boolean listEnabled = null;
        Boolean listLoaded = null;
        Boolean ruleExists = null;
        String ruleVerification = "not_available";
        boolean removed = false;
        String removedKind = null;
        try {
            if ("pattern".equals(type) && filterManager != null && rule.getListId() != null) {
                FilterStoreConfiguration config = filterManager.getFilterStoreConfigurationById(rule.getListId());
                if (config == null) {
                    listExists = false;
                    listEnabled = false;
                    listLoaded = false;
                    removed = true;
                    removedKind = "list";
                    source = "filterManager";
                } else {
                    listExists = true;
                    listEnabled = config.isEnabled();
                    resolvedName = config.getName();
                    source = "filterManager";
                    if (!config.isEnabled()) {
                        listLoaded = false;
                        ruleVerification = "list_disabled";
                    } else {
                        FilterStore store = filterManager.getFilterStore(rule.getListId());
                        listLoaded = store != null;
                        if (store == null) {
                            ruleVerification = "list_not_loaded";
                        } else if (isIndexedPatternCategory(config.getCategory())) {
                            ruleExists = null;
                            ruleVerification = "not_verifiable_indexed";
                        } else if (rule.getRuleId() == null) {
                            ruleExists = null;
                            ruleVerification = "no_rule_id";
                        } else {
                            Filter match = store.get(rule.getRuleId());
                            if (match != null) {
                                ruleExists = true;
                                ruleVerification = "verified_present";
                            } else {
                                Collection<Filter> filters = store.getFilters();
                                if (filters != null && !filters.isEmpty()) {
                                    ruleExists = false;
                                    ruleVerification = "verified_absent";
                                    removed = true;
                                    removedKind = "rule";
                                } else {
                                    ruleExists = null;
                                    ruleVerification = "not_verifiable_empty_store";
                                }
                            }
                        }
                    }
                }
            } else if ("pattern".equals(type) && filterManager == null && rule.getListName() != null) {
                resolvedName = rule.getListName();
                source = "event";
                ruleVerification = "not_available";
            } else if ("pattern".equals(type) && filterManager != null) {
                resolvedName = rule.getListName();
                source = resolvedName != null ? "event" : null;
                ruleVerification = "no_list_id";
            } else if (("list".equals(type) || "whitelist".equals(type))
                    && domainBlacklistService != null && rule.getListId() != null) {
                DomainFilter<?> filter = domainBlacklistService.getFilter(rule.getListId());
                listLoaded = filter != null;
                if (filter != null) {
                    resolvedName = filter.getName();
                    listExists = true;
                    listEnabled = true;
                    source = "domainBlacklistService";
                    ruleVerification = "not_verifiable";
                } else {
                    listExists = false;
                    listEnabled = false;
                    removed = true;
                    removedKind = "list";
                    source = "domainBlacklistService";
                }
            } else if ("central".equals(type)) {
                if (centralDomainRuleService == null) {
                    ruleVerification = "not_available";
                } else if (rule.getRuleId() == null) {
                    ruleVerification = "no_rule_id";
                } else {
                    source = "centralDomainRuleService";
                    List<CentralDomainRuleService.ResolvedRule> rules =
                            centralDomainRuleService.resolveAllRules();
                    CentralDomainRuleService.ResolvedRule matched = findCentralMatch(rules, rule, ruleScope);
                    if (matched != null) {
                        ruleExists = true;
                        ruleVerification = "verified_present";
                        resolvedName = matched.domain();
                    } else {
                        ruleExists = false;
                        ruleVerification = "verified_absent";
                        removed = true;
                        removedKind = "rule";
                    }
                }
            } else if ("exception".equals(type)) {
                if (temporaryExceptionService == null) {
                    ruleVerification = "not_available";
                } else if (rule.getRuleId() == null) {
                    ruleVerification = "no_rule_id";
                } else {
                    source = "temporaryExceptionService";
                    TemporaryExceptionService.ActiveException active =
                            temporaryExceptionService.getActiveById(rule.getRuleId());
                    if (active != null) {
                        ruleExists = true;
                        ruleVerification = "verified_present";
                    } else {
                        ruleVerification = "not_verifiable";
                    }
                }
            } else if ("https_exception".equals(type)) {
                if (sslExceptionService == null) {
                    ruleVerification = "not_available";
                } else if (rule.getRuleId() == null) {
                    ruleVerification = "no_rule_id";
                } else {
                    source = "sslExceptionService";
                    boolean found = false;
                    List<SslExactException> exceptions = sslExceptionService.getEnabledExactExceptions();
                    if (exceptions != null) {
                        for (SslExactException exception : exceptions) {
                            if (exception == null) {
                                continue;
                            }
                            if (rule.getRuleId().equals(exception.getId())
                                    || (exception.getHost() != null
                                    && exception.getHost().equalsIgnoreCase(rule.getRuleId()))) {
                                found = true;
                                break;
                            }
                        }
                    }
                    if (found) {
                        ruleExists = true;
                        ruleVerification = "verified_present";
                    } else {
                        ruleVerification = "not_verifiable";
                    }
                }
            } else if ("none".equals(type)) {
                ruleVerification = "no_rule";
            } else if (rule.getListName() != null) {
                resolvedName = rule.getListName();
                source = "event";
            }
        } catch (RuntimeException e) {
            log.debug("List/rule resolution failed for event: {}", e.getClass().getSimpleName());
            ruleVerification = "lookup_failed";
            removed = false;
            removedKind = null;
        }
        return new RuleResolution(type, rule.getRuleId(), rule.getListId(), rule.getProfileId(),
                resolvedName, source, listExists, listEnabled, listLoaded, ruleExists,
                ruleVerification, removed, removedKind);
    }

    /**
     * Resolves a central rule reference exactly: numeric rule id first (the
     * id is unique across scopes/devices/users), with scope check when both
     * sides carry one; legacy domain references fall back to a scope-aware
     * domain match so a removed DEVICE rule is not masked by a same-domain
     * USER/global rule.
     */
    static CentralDomainRuleService.ResolvedRule findCentralMatch(
            List<CentralDomainRuleService.ResolvedRule> rules, DeviceEventRule rule, String ruleScope) {
        if (rules == null || rules.isEmpty() || rule == null || rule.getRuleId() == null) {
            return null;
        }
        String ref = rule.getRuleId().trim();
        if (ref.isEmpty()) {
            return null;
        }
        String wantedScope = ruleScope != null ? ruleScope.trim().toUpperCase(Locale.ROOT) : null;
        if (wantedScope != null && wantedScope.isEmpty()) {
            wantedScope = null;
        }
        Long numericId = parseCentralRuleId(ref);
        if (numericId != null) {
            for (CentralDomainRuleService.ResolvedRule candidate : rules) {
                if (candidate == null || candidate.id() == null || candidate.id().longValue() != numericId) {
                    continue;
                }
                if (wantedScope != null && candidate.scope() != null
                        && !wantedScope.equals(candidate.scope().name())) {
                    return null;
                }
                return candidate;
            }
            // Exact id no longer exists: never fall back to another rule with
            // the same domain in a different scope/device/user.
            return null;
        }
        CentralDomainRuleService.ResolvedRule fallback = null;
        for (CentralDomainRuleService.ResolvedRule candidate : rules) {
            if (candidate == null || candidate.domain() == null
                    || !candidate.domain().equalsIgnoreCase(ref)) {
                continue;
            }
            if (wantedScope != null) {
                if (candidate.scope() == null || !wantedScope.equals(candidate.scope().name())) {
                    continue;
                }
                return candidate;
            }
            if (candidate.scope() == null) {
                return candidate;
            }
            if (fallback == null) {
                fallback = candidate;
            }
        }
        return fallback;
    }

    private static Long parseCentralRuleId(String ref) {
        if (ref == null || ref.isEmpty() || !ref.matches("[0-9]{1,18}")) {
            return null;
        }
        try {
            return Long.parseLong(ref);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isIndexedPatternCategory(Category category) {
        return category == Category.ADS
                || category == Category.TRACKER_BLOCKER
                || category == Category.MALWARE;
    }

    public static boolean isListJumpAllowed(String ruleState) {
        return STATE_ACTIVE.equals(ruleState)
                || STATE_NOT_VERIFIABLE.equals(ruleState)
                || STATE_NOT_VERIFIABLE_INDEXED.equals(ruleState);
    }

    public static boolean isRulePresentForJump(RuleResolution resolution) {
        return resolution != null && !resolution.removed
                && !STATE_LOOKUP_FAILED.equals(resolution.ruleState())
                && !STATE_NO_RULE.equals(resolution.ruleState());
    }

    public static boolean sameRef(String a, String b) {
        return Objects.equals(a, b);
    }
}
