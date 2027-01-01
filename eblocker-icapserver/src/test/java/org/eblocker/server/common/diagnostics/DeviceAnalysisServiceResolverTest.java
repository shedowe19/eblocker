package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.SslExceptionService;
import org.eblocker.server.icap.filter.FilterManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies that #99 DeviceAnalysisService uses the injected shared
 * RuleReferenceResolver, including the extended central/exception states that
 * RequestHandler now emits into run-scoped FILTER_DECISION events.
 */
class DeviceAnalysisServiceResolverTest {

    private CentralDomainRuleService centralDomainRuleService;
    private TemporaryExceptionService temporaryExceptionService;
    private DeviceAnalysisService service;

    @BeforeEach
    void setUp() {
        FilterManager filterManager = mock(FilterManager.class);
        DomainBlacklistService domainBlacklistService = mock(DomainBlacklistService.class);
        centralDomainRuleService = mock(CentralDomainRuleService.class);
        temporaryExceptionService = mock(TemporaryExceptionService.class);
        SslExceptionService sslExceptionService = mock(SslExceptionService.class);
        RuleReferenceResolver resolver = new RuleReferenceResolver(filterManager, domainBlacklistService,
                centralDomainRuleService, temporaryExceptionService, sslExceptionService);
        service = new DeviceAnalysisService(
                mock(DiagnosticRunService.class), mock(DiagnosticRunStore.class),
                mock(DeviceEventRecorder.class), temporaryExceptionService, mock(DeviceService.class),
                filterManager, domainBlacklistService, new DiagnosticRunAuditLog(),
                mock(DiagnosticAuditStore.class),
                Clock.fixed(Instant.parse("2030-01-01T10:00:00Z"), ZoneOffset.UTC),
                new ObjectMapper(), 500, Runnable::run, resolver);
    }

    @Test
    void resolveRuleUsesExtendedCentralAndExceptionStatesForRunEvents() {
        when(centralDomainRuleService.resolveAllRules()).thenReturn(List.of(
                new CentralDomainRuleService.ResolvedRule("central.example", CentralDomainRule.Action.BLOCK,
                        false, 42, CentralDomainRule.Scope.DEVICE)));
        Map<String, Object> active = service.resolveRule(
                new DeviceEventRule("central", "42", null, "central.example", null));
        assertEquals("centralDomainRuleService", active.get("listNameSource"));
        assertEquals("central.example", active.get("listName"));
        assertEquals("verified_present", active.get("ruleVerification"));
        assertEquals(false, active.get("removed"));

        when(centralDomainRuleService.resolveAllRules()).thenReturn(List.of());
        Map<String, Object> removed = service.resolveRule(
                new DeviceEventRule("central", "42", null, "central.example", null));
        assertEquals("verified_absent", removed.get("ruleVerification"));
        assertEquals(true, removed.get("removed"));
        assertEquals("rule", removed.get("removedKind"));
        assertEquals(DeviceAnalysisService.KEY_RULE_REMOVED, removed.get("removedLabelKey"));

        when(temporaryExceptionService.getActiveById("exc-1")).thenReturn(
                new TemporaryExceptionService.ActiveException("exc-1", "run-1", "device:1",
                        "example.com", Instant.parse("2030-01-01T10:15:00Z")));
        Map<String, Object> activeException = service.resolveRule(
                new DeviceEventRule("exception", "exc-1", null, null, null));
        assertEquals("temporaryExceptionService", activeException.get("listNameSource"));
        assertEquals("verified_present", activeException.get("ruleVerification"));
        assertEquals(false, activeException.get("removed"));

        when(temporaryExceptionService.getActiveById("exc-1")).thenReturn(null);
        Map<String, Object> goneException = service.resolveRule(
                new DeviceEventRule("exception", "exc-1", null, null, null));
        assertEquals("not_verifiable", goneException.get("ruleVerification"));
        assertFalse((Boolean) goneException.get("removed"));
        assertTrue(goneException.containsKey("ruleVerification"));
    }
}
