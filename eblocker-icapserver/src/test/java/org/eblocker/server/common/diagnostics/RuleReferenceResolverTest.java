package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.blacklist.DomainFilter;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.http.service.SslExceptionService;
import org.eblocker.server.icap.filter.FilterManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RuleReferenceResolverTest {

    private FilterManager filterManager;
    private DomainBlacklistService domainBlacklistService;
    private CentralDomainRuleService centralDomainRuleService;
    private TemporaryExceptionService temporaryExceptionService;
    private SslExceptionService sslExceptionService;
    private RuleReferenceResolver resolver;

    @BeforeEach
    void setUp() {
        filterManager = mock(FilterManager.class);
        domainBlacklistService = mock(DomainBlacklistService.class);
        centralDomainRuleService = mock(CentralDomainRuleService.class);
        temporaryExceptionService = mock(TemporaryExceptionService.class);
        sslExceptionService = mock(SslExceptionService.class);
        resolver = new RuleReferenceResolver(filterManager, domainBlacklistService,
                centralDomainRuleService, temporaryExceptionService, sslExceptionService);
    }

    @Test
    void centralRuleResolvesExactIdAndScopeAcrossSameDomainRules() {
        when(centralDomainRuleService.resolveAllRules()).thenReturn(List.of(
                new CentralDomainRuleService.ResolvedRule("same.example", CentralDomainRule.Action.BLOCK,
                        false, 10, CentralDomainRule.Scope.DEVICE),
                new CentralDomainRuleService.ResolvedRule("same.example", CentralDomainRule.Action.ALLOW,
                        true, 11, CentralDomainRule.Scope.USER),
                new CentralDomainRuleService.ResolvedRule("same.example", CentralDomainRule.Action.BLOCK,
                        false, 12, null)));

        RuleReferenceResolver.RuleResolution device = resolver.resolve(
                new DeviceEventRule("central", "10", null, "same.example", null), "DEVICE");
        assertEquals("verified_present", device.ruleVerification);
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, device.ruleState());
        assertFalse(device.removed);
        assertEquals("same.example", device.listName);
        assertEquals("centralDomainRuleService", device.listNameSource);

        RuleReferenceResolver.RuleResolution user = resolver.resolve(
                new DeviceEventRule("central", "11", null, "same.example", null), "USER");
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, user.ruleState());
        RuleReferenceResolver.RuleResolution global = resolver.resolve(
                new DeviceEventRule("central", "12", null, "same.example", null), null);
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, global.ruleState());

        // Removed DEVICE rule (id 13) is reported removed even though same-domain
        // USER/global rules exist: exact id never falls back to another scope.
        RuleReferenceResolver.RuleResolution removedDevice = resolver.resolve(
                new DeviceEventRule("central", "13", null, "same.example", null), "DEVICE");
        assertEquals("verified_absent", removedDevice.ruleVerification);
        assertEquals(RuleReferenceResolver.STATE_RULE_REMOVED, removedDevice.ruleState());
        assertTrue(removedDevice.removed);
        assertEquals("rule", removedDevice.removedKind);
        assertEquals(DeviceAnalysisService.KEY_RULE_REMOVED, removedDevice.toMap().get("removedLabelKey"));

        // Scope mismatch on an existing id is not reported active.
        RuleReferenceResolver.RuleResolution wrongScope = resolver.resolve(
                new DeviceEventRule("central", "11", null, "same.example", null), "DEVICE");
        assertEquals(RuleReferenceResolver.STATE_RULE_REMOVED, wrongScope.ruleState());

        // Legacy domain-only references fall back scope-aware.
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, resolver.resolve(
                new DeviceEventRule("central", "same.example", null, null, null), "DEVICE").ruleState());
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, resolver.resolve(
                new DeviceEventRule("central", "same.example", null, null, null), "USER").ruleState());
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, resolver.resolve(
                new DeviceEventRule("central", "same.example", null, null, null), null).ruleState());

        when(centralDomainRuleService.resolveAllRules()).thenReturn(List.of());
        RuleReferenceResolver.RuleResolution removed = resolver.resolve(
                new DeviceEventRule("central", "10", null, "same.example", null), "DEVICE");
        assertEquals("verified_absent", removed.ruleVerification);
        assertEquals(RuleReferenceResolver.STATE_RULE_REMOVED, removed.ruleState());
        assertTrue(removed.removed);
        assertEquals("rule", removed.removedKind);
        assertEquals(DeviceAnalysisService.KEY_RULE_REMOVED, removed.toMap().get("removedLabelKey"));
    }

    @Test
    void temporaryExceptionActiveAndNotVerifiableState() {
        when(temporaryExceptionService.getActiveById("exc-1")).thenReturn(
                new TemporaryExceptionService.ActiveException("exc-1", "run-1", "device:1",
                        "example.com", Instant.parse("2030-01-01T10:10:00Z")));
        RuleReferenceResolver.RuleResolution active = resolver.resolve(
                new DeviceEventRule("exception", "exc-1", null, null, null));
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, active.ruleState());
        assertFalse(active.removed);

        when(temporaryExceptionService.getActiveById("exc-2")).thenReturn(null);
        RuleReferenceResolver.RuleResolution gone = resolver.resolve(
                new DeviceEventRule("exception", "exc-2", null, null, null));
        assertEquals("not_verifiable", gone.ruleVerification);
        assertEquals(RuleReferenceResolver.STATE_NOT_VERIFIABLE, gone.ruleState());
        assertFalse(gone.removed);
    }

    @Test
    void httpsExactExceptionActiveAndMissingState() {
        SslExactException exception = new SslExactException();
        exception.setId("ssl-1");
        exception.setHost("secure.example");
        exception.setEnabled(true);
        when(sslExceptionService.getEnabledExactExceptions()).thenReturn(List.of(exception));

        RuleReferenceResolver.RuleResolution active = resolver.resolve(
                new DeviceEventRule("https_exception", "secure.example", null, null, null));
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, active.ruleState());
        assertEquals("sslExceptionService", active.listNameSource);

        RuleReferenceResolver.RuleResolution missing = resolver.resolve(
                new DeviceEventRule("https_exception", "missing.example", null, null, null));
        assertEquals("not_verifiable", missing.ruleVerification);
        assertFalse(missing.removed);
    }

    @Test
    void lookupFailureAndNoneStates() {
        when(filterManager.getFilterStoreConfigurationById(7)).thenThrow(new RuntimeException("lookup failed"));
        RuleReferenceResolver.RuleResolution failed = resolver.resolve(
                new DeviceEventRule("pattern", "||x.example^", 7, "List", 3));
        assertEquals("lookup_failed", failed.ruleVerification);
        assertEquals(RuleReferenceResolver.STATE_LOOKUP_FAILED, failed.ruleState());
        assertFalse(failed.removed);

        RuleReferenceResolver.RuleResolution none = resolver.resolve(
                new DeviceEventRule("none", null, null, null, null));
        assertEquals("no_rule", none.ruleVerification);
        assertEquals(RuleReferenceResolver.STATE_NO_RULE, none.ruleState());
        assertNull(none.removedKind);
    }

    @Test
    void whitelistTypeResolvesViaDomainFilterListReference() {
        DomainFilter<?> filter = mock(DomainFilter.class);
        when(filter.getName()).thenReturn("Custom whitelist");
        when(domainBlacklistService.getFilter(44)).thenReturn(filter);
        RuleReferenceResolver.RuleResolution active = resolver.resolve(
                new DeviceEventRule("whitelist", null, 44, "Stored name", 2));
        assertEquals("Custom whitelist", active.listName);
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, active.ruleState());
        assertFalse(active.removed);

        when(domainBlacklistService.getFilter(45)).thenReturn(null);
        RuleReferenceResolver.RuleResolution removed = resolver.resolve(
                new DeviceEventRule("whitelist", null, 45, "Stored name", 2));
        assertEquals(RuleReferenceResolver.STATE_LIST_REMOVED, removed.ruleState());
        assertTrue(removed.removed);
        assertEquals("list", removed.removedKind);

        RuleReferenceResolver.RuleResolution noRef = resolver.resolve(
                new DeviceEventRule("whitelist", null, null, null, 2));
        assertEquals(RuleReferenceResolver.STATE_NOT_VERIFIABLE, noRef.ruleState());
        assertFalse(noRef.removed);
    }

    @Test
    void listTypePresentMapsToActiveRuleStateButKeepsLegacyVerification() {
        DomainFilter<?> filter = mock(DomainFilter.class);
        when(filter.getName()).thenReturn("Domain list");
        when(domainBlacklistService.getFilter(5)).thenReturn(filter);
        RuleReferenceResolver.RuleResolution resolution = resolver.resolve(
                new DeviceEventRule("list", null, 5, null, 2));
        assertEquals("not_verifiable", resolution.ruleVerification);
        assertEquals("Domain list", resolution.listName);
        assertEquals(RuleReferenceResolver.STATE_ACTIVE, resolution.ruleState());
        Map<String, Object> map = resolution.toMap();
        assertEquals("not_verifiable", map.get("ruleVerification"));
        assertEquals(true, map.get("listExists"));
        assertNull(map.get("removedKind"));
        assertFalse(map.containsKey("removedKind"));
    }
}
