package org.eblocker.server.icap.transaction.processor.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.blacklist.BlockedDomainLog;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.parentalcontrol.Category;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunProgress;
import org.eblocker.server.common.diagnostics.DiagnosticRunState;
import org.eblocker.server.common.diagnostics.DiagnosticRunStore;
import org.eblocker.server.common.recorder.DeviceEvent;
import org.eblocker.server.common.recorder.DeviceEventQueryResult;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventStage;
import org.eblocker.server.common.service.DomainRecordingService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.icap.filter.AbstractFilter;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterResult;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PatternBlockerUtilsEventHookTest {

    private static final String DEVICE_ID = "device:000000000000";

    private ObjectMapper mapper;
    private DeviceEventRecorder recorder;
    private ExecutorService executor;
    private DiagnosticRun run;
    private DeviceService deviceService;
    private BlockedDomainLog blockedDomainLog;
    private FilterStatisticsService filterStatisticsService;
    private DomainRecordingService domainRecordingService;
    private FilterManager filterManager;
    private UserService userService;
    private Session session;
    private Transaction transaction;
    private Device device;

    @BeforeEach
    void setUp() {
        mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        Clock clock = Clock.fixed(Instant.parse("2026-12-31T09:00:00Z"), ZoneOffset.UTC);
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "pattern-event-hook-test");
            t.setDaemon(true);
            return t;
        });
        recorder = new DeviceEventRecorder(mock(DiagnosticRunStore.class), mapper, clock, executor,
                100, 2097152L, 50, 120L);
        run = new DiagnosticRun();
        run.setId("run-000000000000000000000001");
        run.setTool("DEVICE_ANALYSIS");
        run.setDeviceId(DEVICE_ID);
        run.setState(DiagnosticRunState.RUNNING);
        run.setStartedAt(clock.instant());
        run.setEndsAt(clock.instant().plusSeconds(600));
        run.setExpiresAt(clock.instant().plusSeconds(3660));
        run.setProgress(new DiagnosticRunProgress());
        recorder.onRunStarted(run);

        device = new Device();
        device.setId(DEVICE_ID);
        device.setOperatingUser(1);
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

        session = mock(Session.class);
        when(session.getDeviceId()).thenReturn(DEVICE_ID);
        transaction = mock(Transaction.class);
        when(transaction.getOriginalClientIP()).thenReturn(IpAddress.parse("192.168.3.4"));
    }

    @AfterEach
    void tearDown() {
        recorder.shutdown();
        executor.shutdownNow();
    }

    @Test
    void blockedPatternEmitsDecisionWithRuleListProfileAndNoRequestContent() throws Exception {
        DefaultFullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET,
                "https://www.evil.com/SECRET_PATH?token=SECRET_QUERY",
                Unpooled.copiedBuffer("SECRET_BODY", StandardCharsets.UTF_8));
        request.headers().add(HttpHeaders.Names.AUTHORIZATION, "Bearer SECRET_AUTH");
        request.headers().add(HttpHeaders.Names.COOKIE, "sid=SECRET_COOKIE");
        request.headers().add("X-Secret-Header", "SECRET_HEADER");
        when(transaction.getRequest()).thenReturn(request);
        when(transaction.getUrl()).thenReturn("https://www.evil.com/SECRET_PATH?token=SECRET_QUERY");
        when(transaction.isThirdParty()).thenReturn(true);

        AbstractFilter decider = mock(AbstractFilter.class);
        when(decider.getDomain()).thenReturn("evil.com");
        when(decider.getDefinition()).thenReturn("||evil.com^");
        when(decider.getSourceId()).thenReturn(42);
        when(filterManager.getSourceName(decider)).thenReturn("Ads list");

        PatternBlockerUtils utils = new PatternBlockerUtils(true, deviceService, blockedDomainLog,
                filterStatisticsService, domainRecordingService, filterManager, userService, recorder);
        utils.countBlockedDomain(Category.TRACKERS, FilterResult.block(decider), session, transaction);

        verify(filterStatisticsService).countBlocked("pattern", IpAddress.parse("192.168.3.4"), "TRACKERS");
        verify(blockedDomainLog).addEntry(DEVICE_ID, "evil.com", Category.TRACKERS);
        verify(domainRecordingService).log(device, "www.evil.com", true, true);

        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(2, result.getEvents().size());
        DeviceEvent decision = result.getEvents().get(0);
        assertEquals(DeviceEventStage.FILTER_DECISION, decision.getStage());
        assertEquals("blocked", decision.getDecision());
        assertEquals("evil.com", decision.getDomain());
        assertEquals("pattern", decision.getRule().getType());
        assertEquals("||evil.com^", decision.getRule().getRuleId());
        assertEquals(42, decision.getRule().getListId());
        assertEquals("Ads list", decision.getRule().getListName());
        assertEquals(7, decision.getRule().getProfileId());
        assertEquals("pattern", decision.getSource());
        assertEquals(DeviceEventStage.ABORT, result.getEvents().get(1).getStage());
        assertEquals("blocked", result.getEvents().get(1).getDecision());

        String json = mapper.writeValueAsString(result.getEvents());
        for (String secret : List.of("SECRET_PATH", "SECRET_QUERY", "SECRET_BODY", "SECRET_AUTH",
                "SECRET_COOKIE", "SECRET_HEADER", "Authorization", "Cookie", "/SECRET")) {
            assertFalse(json.contains(secret), "secret leaked: " + secret + " in " + json);
        }
    }

    @Test
    void passedPatternEmitsAllowedDecisionOnly() throws Exception {
        when(transaction.getUrl()).thenReturn("https://www.good.com/SECRET_PATH?token=SECRET_QUERY");
        PatternBlockerUtils utils = new PatternBlockerUtils(true, deviceService, blockedDomainLog,
                filterStatisticsService, domainRecordingService, filterManager, userService, recorder);
        utils.countPassedDomain(session, transaction);

        verify(domainRecordingService).log(device, "www.good.com", false, true);
        DeviceEventQueryResult result = recorder.queryEvents(run, 0, null, null, 100);
        assertEquals(1, result.getEvents().size());
        DeviceEvent event = result.getEvents().get(0);
        assertEquals(DeviceEventStage.FILTER_DECISION, event.getStage());
        assertEquals("allowed", event.getDecision());
        assertEquals("www.good.com", event.getDomain());
        assertEquals("pattern", event.getRule().getType());
        assertEquals(7, event.getRule().getProfileId());
        assertFalse(mapper.writeValueAsString(event).contains("SECRET"));
    }

    @Test
    void recorderFailureDoesNotBreakPatternBlockerCounters() {
        DeviceEventRecorder failing = mock(DeviceEventRecorder.class);
        when(failing.isCapturingDevice(DEVICE_ID)).thenReturn(true);
        doThrow(new RuntimeException("SECRET_FAILURE")).when(failing)
                .recordFilterDecision(anyString(), anyString(), anyString(), anyString(), any(),
                        any(), any(), any(), any(), anyString());
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");
        PatternBlockerUtils utils = new PatternBlockerUtils(true, deviceService, blockedDomainLog,
                filterStatisticsService, domainRecordingService, filterManager, userService, failing);
        utils.countPassedDomain(session, transaction);
        verify(domainRecordingService).log(device, "www.good.com", false, true);
        assertTrue(true);
    }

    @Test
    void withoutActiveCaptureSkipsListNameAndProfileLookups() {
        DeviceEventRecorder inactive = mock(DeviceEventRecorder.class);
        when(inactive.isCapturingDevice(DEVICE_ID)).thenReturn(false);
        when(transaction.getUrl()).thenReturn("https://www.good.com/secret?token=SECRET");
        PatternBlockerUtils utils = new PatternBlockerUtils(true, deviceService, blockedDomainLog,
                filterStatisticsService, domainRecordingService, filterManager, userService, inactive);
        utils.countPassedDomain(session, transaction);
        verify(domainRecordingService).log(device, "www.good.com", false, true);
        verifyNoInteractions(filterManager);
        verify(userService, never()).getUserById(anyInt());
        verify(inactive, never()).recordFilterDecision(anyString(), anyString(), anyString(), anyString(),
                any(), any(), any(), any(), any(), anyString());
    }

    @Test
    void capturingCheckFailureIsFailOpen() {
        DeviceEventRecorder failing = mock(DeviceEventRecorder.class);
        when(failing.isCapturingDevice(DEVICE_ID)).thenThrow(new RuntimeException("SECRET_CAPTURE_FAILURE"));
        when(transaction.getUrl()).thenReturn("https://www.good.com/index.html");
        PatternBlockerUtils utils = new PatternBlockerUtils(true, deviceService, blockedDomainLog,
                filterStatisticsService, domainRecordingService, filterManager, userService, failing);
        utils.countPassedDomain(session, transaction);
        verify(domainRecordingService).log(device, "www.good.com", false, true);
    }
}
