package org.eblocker.server.icap.transaction.processor.filter;

import org.eblocker.server.common.blacklist.BlockedDomainLog;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.WhiteListConfig;
import org.eblocker.server.common.data.parentalcontrol.Category;
import org.eblocker.server.common.page.PageContext;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.recorder.FilterDecisionRecorder;
import org.eblocker.server.common.service.DomainRecordingService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.icap.filter.AbstractFilter;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterResult;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PatternBlockerUtilsDecisionHookTest {

    private static final String DEVICE_ID = "device:000000000000";

    private Device device;
    private DeviceService deviceService;
    private BlockedDomainLog blockedDomainLog;
    private FilterStatisticsService filterStatisticsService;
    private DomainRecordingService domainRecordingService;
    private FilterManager filterManager;
    private UserService userService;
    private DeviceEventRecorder eventRecorder;
    private FilterDecisionRecorder decisionRecorder;
    private Session session;
    private Transaction transaction;

    @BeforeEach
    void setUp() {
        device = new Device();
        device.setId(DEVICE_ID);
        device.setOperatingUser(1);
        device.setDomainRecordingEnabled(true);
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(device);
        blockedDomainLog = mock(BlockedDomainLog.class);
        filterStatisticsService = mock(FilterStatisticsService.class);
        domainRecordingService = mock(DomainRecordingService.class);
        filterManager = mock(FilterManager.class);
        userService = mock(UserService.class);
        UserModule user = mock(UserModule.class);
        when(user.getAssociatedProfileId()).thenReturn(7);
        when(userService.getUserById(1)).thenReturn(user);
        eventRecorder = mock(DeviceEventRecorder.class);
        when(eventRecorder.isCapturingDevice(DEVICE_ID)).thenReturn(true);
        decisionRecorder = mock(FilterDecisionRecorder.class);
        session = mock(Session.class);
        when(session.getDeviceId()).thenReturn(DEVICE_ID);
        transaction = mock(Transaction.class);
        when(transaction.getOriginalClientIP()).thenReturn(IpAddress.parse("192.168.3.4"));
    }

    private PatternBlockerUtils utils() {
        return new PatternBlockerUtils(true, deviceService, blockedDomainLog, filterStatisticsService,
                domainRecordingService, filterManager, userService, eventRecorder, decisionRecorder);
    }

    @Test
    void blockedPatternRecordsTargetHostnameWithRuleListProfileAndNoDuplicateRunEvent() {
        when(transaction.getUrl()).thenReturn("https://www.evil.com/SECRET_PATH?token=SECRET_QUERY");
        when(transaction.isThirdParty()).thenReturn(true);
        AbstractFilter decider = mock(AbstractFilter.class);
        when(decider.getDomain()).thenReturn("evil.com");
        when(decider.getDefinition()).thenReturn("||evil.com^");
        when(decider.getSourceId()).thenReturn(42);
        when(filterManager.getSourceName(decider)).thenReturn("Ads list");

        utils().countBlockedDomain(Category.TRACKERS, FilterResult.block(decider), session, transaction);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.evil.com"),
                org.mockito.ArgumentMatchers.eq("PATTERN"), org.mockito.ArgumentMatchers.eq("blocked"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("pattern"));
        DeviceEventRule rule = ruleCaptor.getValue();
        assertEquals("pattern", rule.getType());
        assertEquals("||evil.com^", rule.getRuleId());
        assertEquals(42, rule.getListId());
        assertEquals("Ads list", rule.getListName());
        assertEquals(7, rule.getProfileId());
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "evil.com", "blocked",
                "pattern", "||evil.com^", 42, "Ads list", 7, null, "pattern");
        verify(eventRecorder, times(1)).recordAbort(DEVICE_ID, "evil.com", "blocked", "pattern");
    }

    @Test
    void passedPatternRecordsNoBlockingRuleProvenanceAndKeepsRunEventShape() {
        when(transaction.getUrl()).thenReturn("https://www.good.com/SECRET_PATH");

        utils().countPassedDomain(session, transaction);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.good.com"),
                org.mockito.ArgumentMatchers.eq("PATTERN"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("pattern"));
        DeviceEventRule rule = ruleCaptor.getValue();
        assertEquals("none", rule.getType());
        assertNull(rule.getRuleId());
        assertNull(rule.getListId());
        assertNull(rule.getListName());
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "www.good.com", "allowed",
                "pattern", null, null, null, 7, null, "pattern");
        verify(eventRecorder, never()).recordAbort(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void recordingDisabledSkipsPersistentDecisionAndProvenanceLookups() {
        device.setDomainRecordingEnabled(false);
        when(eventRecorder.isCapturingDevice(DEVICE_ID)).thenReturn(false);
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");

        utils().countPassedDomain(session, transaction);

        verifyNoInteractions(decisionRecorder);
        verifyNoInteractions(filterManager);
        verify(userService, never()).getUserById(anyInt());
    }

    @Test
    void decisionRecorderFailureIsFailOpenForCountersAndRecording() {
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");
        doThrow(new RuntimeException("SECRET_DECISION_FAILURE")).when(decisionRecorder)
                .recordDecision(anyString(), anyString(), anyString(), anyString(), any(), any(), anyString());

        utils().countPassedDomain(session, transaction);

        verify(domainRecordingService).log(device, "www.good.com", false, true);
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "www.good.com", "allowed",
                "pattern", null, null, null, 7, null, "pattern");
    }

    @Test
    void runRecorderFailureDoesNotSuppressPersistentDecisionRecorder() {
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");
        doThrow(new RuntimeException("SECRET_RUN_FAILURE")).when(eventRecorder)
                .recordFilterDecision(anyString(), anyString(), anyString(), anyString(), any(), any(),
                        any(), any(), any(), anyString());

        utils().countPassedDomain(session, transaction);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder, times(1)).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.good.com"),
                org.mockito.ArgumentMatchers.eq("PATTERN"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("pattern"));
        assertEquals("none", ruleCaptor.getValue().getType());
        verify(domainRecordingService).log(device, "www.good.com", false, true);
    }

    @Test
    void passedPatternTagsExplicitWhitelistProvenanceWithoutChangingRunEventShape() {
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");
        when(transaction.getAllowRule()).thenReturn(
                new DeviceEventRule("whitelist", null, 44, "Custom whitelist", null));
        when(transaction.getAllowRuleScope()).thenReturn(null);

        utils().countPassedDomain(session, transaction);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.good.com"),
                org.mockito.ArgumentMatchers.eq("PATTERN"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("pattern"));
        DeviceEventRule rule = ruleCaptor.getValue();
        assertEquals("whitelist", rule.getType());
        assertNull(rule.getRuleId());
        assertEquals(44, rule.getListId());
        assertEquals("Custom whitelist", rule.getListName());
        assertEquals(7, rule.getProfileId());
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "www.good.com", "allowed",
                "pattern", null, null, null, 7, null, "pattern");
        verify(decisionRecorder, times(1)).recordDecision(anyString(), anyString(), anyString(),
                anyString(), any(), any(), anyString());
    }

    @Test
    void passedPatternTagsCentralAllowProvenanceWithScope() {
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");
        when(transaction.getAllowRule()).thenReturn(
                new DeviceEventRule("central", "42", null, "good.com", null));
        when(transaction.getAllowRuleScope()).thenReturn("USER");

        utils().countPassedDomain(session, transaction);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.good.com"),
                org.mockito.ArgumentMatchers.eq("PATTERN"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.eq("USER"),
                org.mockito.ArgumentMatchers.eq("pattern"));
        DeviceEventRule rule = ruleCaptor.getValue();
        assertEquals("central", rule.getType());
        assertEquals("42", rule.getRuleId());
        assertEquals("good.com", rule.getListName());
        assertEquals(7, rule.getProfileId());
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "www.good.com", "allowed",
                "pattern", null, null, null, 7, null, "pattern");
    }

    @Test
    void passedPatternTagsTemporaryExceptionProvenanceWithExceptionId() {
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");
        when(transaction.getAllowRule()).thenReturn(
                new DeviceEventRule("exception", "exc-device-1", null, null, null));

        utils().countPassedDomain(session, transaction);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.good.com"),
                org.mockito.ArgumentMatchers.eq("PATTERN"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("pattern"));
        assertEquals("exception", ruleCaptor.getValue().getType());
        assertEquals("exc-device-1", ruleCaptor.getValue().getRuleId());
        assertEquals(7, ruleCaptor.getValue().getProfileId());
        verify(eventRecorder, times(1)).recordFilterDecision(DEVICE_ID, "www.good.com", "allowed",
                "pattern", null, null, null, 7, null, "pattern");
    }

    @Test
    void passedPatternKeepsUnknownNoneForPageContextWhitelistWithoutCausalCategorySignal() {
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");
        PageContext pageContext = new PageContext(null, "https://www.good.com/", IpAddress.parse("192.168.3.4"));
        // Ads-only page whitelist must not tag an unrelated (e.g. tracker) pass,
        // and even the matching category has no per-request causal signal here.
        pageContext.setWhiteListConfig(new WhiteListConfig(true, false));
        when(transaction.getPageContext()).thenReturn(pageContext);

        utils().countPassedDomain(session, transaction);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.good.com"),
                org.mockito.ArgumentMatchers.eq("PATTERN"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("pattern"));
        assertEquals("none", ruleCaptor.getValue().getType());
        assertNull(ruleCaptor.getValue().getRuleId());
        assertNull(ruleCaptor.getValue().getListId());
        assertNull(ruleCaptor.getValue().getListName());
        assertEquals(7, ruleCaptor.getValue().getProfileId());
    }

    @Test
    void passedPatternFallsBackToFilterResultAllowSourceWhenProvenanceNotSet() {
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");
        org.eblocker.server.icap.filter.Filter decider = mock(org.eblocker.server.icap.filter.Filter.class);
        when(decider.getDefinition()).thenReturn("temporary-exception");
        when(transaction.getFilterResult()).thenReturn(
                org.eblocker.server.icap.filter.FilterResult.pass(decider));

        utils().countPassedDomain(session, transaction);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.good.com"),
                org.mockito.ArgumentMatchers.eq("PATTERN"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("pattern"));
        assertEquals("exception", ruleCaptor.getValue().getType());
        assertNull(ruleCaptor.getValue().getRuleId());
    }

    @Test
    void passedPatternStillWorksWhenRunRecorderIsInactive() {
        when(eventRecorder.isCapturingDevice(DEVICE_ID)).thenReturn(false);
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");

        utils().countPassedDomain(session, transaction);

        ArgumentCaptor<DeviceEventRule> ruleCaptor = ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder).recordDecision(org.mockito.ArgumentMatchers.eq(DEVICE_ID),
                org.mockito.ArgumentMatchers.eq("www.good.com"),
                org.mockito.ArgumentMatchers.eq("PATTERN"), org.mockito.ArgumentMatchers.eq("allowed"),
                ruleCaptor.capture(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.eq("pattern"));
        assertEquals("none", ruleCaptor.getValue().getType());
        verify(eventRecorder, never()).recordFilterDecision(anyString(), anyString(), anyString(),
                anyString(), any(), any(), any(), any(), any(), anyString());
    }
}
