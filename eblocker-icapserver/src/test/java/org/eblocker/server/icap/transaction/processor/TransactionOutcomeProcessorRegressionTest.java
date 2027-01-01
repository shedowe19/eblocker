package org.eblocker.server.icap.transaction.processor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.HttpsShieldMode;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.UserProfileModule;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunProgress;
import org.eblocker.server.common.diagnostics.DiagnosticRunState;
import org.eblocker.server.common.diagnostics.DiagnosticRunStore;
import org.eblocker.server.common.malware.MalwareFilterService;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.recorder.DeviceEvent;
import org.eblocker.server.common.recorder.DeviceEventQueryResult;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DeviceEventStage;
import org.eblocker.server.common.recorder.DeviceEventStageAvailability;
import org.eblocker.server.common.recorder.DeviceEventAvailability;
import org.eblocker.server.common.recorder.TransactionRecorder;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.common.transaction.TransactionCache;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.icap.filter.Category;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterResult;
import org.eblocker.server.icap.filter.bpjm.BpjmFilterDecision;
import org.eblocker.server.icap.filter.bpjm.BpjmFilterService;
import org.eblocker.server.icap.transaction.AbstractTransaction;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.icap.transaction.TransactionHandler;
import org.eblocker.server.icap.transaction.TransactionProcessor;
import org.eblocker.server.icap.transaction.TransactionProcessorsConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransactionOutcomeProcessorRegressionTest {

    private static final String DEVICE_ID = "device-1";
    private static final Instant NOW = Instant.parse("2026-12-31T09:00:00Z");
    private static final String EICAR = "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*";

    private ExecutorService executor;
    private DeviceEventRecorder recorder;
    private DiagnosticRun run;

    @BeforeEach
    void setUp() {
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "transaction-outcome-regression-test");
            t.setDaemon(true);
            return t;
        });
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        recorder = new DeviceEventRecorder(mock(DiagnosticRunStore.class), mapper,
                Clock.fixed(NOW, ZoneOffset.UTC), executor, 500, 2097152L, 500, 120L);
        run = new DiagnosticRun();
        run.setId("run-000000000000000000000061");
        run.setTool("DEVICE_ANALYSIS");
        run.setDeviceId(DEVICE_ID);
        run.setState(DiagnosticRunState.RUNNING);
        run.setStartedAt(NOW);
        run.setEndsAt(NOW.plusSeconds(600));
        run.setExpiresAt(NOW.plusSeconds(4200));
        run.setProgress(new DiagnosticRunProgress());
        recorder.onRunStarted(run);
    }

    @AfterEach
    void tearDown() {
        recorder.shutdown();
        executor.shutdownNow();
    }

    @Test
    void httpsShieldRequestBlockWithoutDecisionRecordsAbort() {
        FeatureServiceSubscriber featureService = mock(FeatureServiceSubscriber.class);
        when(featureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STANDARD);
        BaseURLs baseURLs = mock(BaseURLs.class);
        when(baseURLs.matchesAny(anyString())).thenReturn(false);
        HttpsShieldRequestProcessor processor = new HttpsShieldRequestProcessor(featureService, baseURLs);
        StubTransaction tx = requestTransaction("https://tracker.net/lib.js");
        tx.getRequest().headers().set("Sec-Fetch-Dest", "script");
        tx.getRequest().headers().set("Sec-Fetch-Site", "cross-site");

        handle(List.of(processor), List.of(), tx);

        DeviceEvent event = singleEvent();
        assertEquals(DeviceEventStage.ABORT, event.getStage());
        assertEquals("block", event.getDecision());
        assertEquals("tracker.net", event.getDomain());
    }

    @Test
    void httpsShieldMediaAdblockBlockWithoutDecisionRecordsAbort() {
        FeatureServiceSubscriber featureService = mock(FeatureServiceSubscriber.class);
        when(featureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        BaseURLs baseURLs = mock(BaseURLs.class);
        when(baseURLs.matchesAny(anyString())).thenReturn(false);
        HttpsShieldMediaAdblockRequestProcessor processor =
                new HttpsShieldMediaAdblockRequestProcessor(featureService, baseURLs);
        StubTransaction tx = requestTransaction("https://www.youtube.com/api/stats/ads?video_id=abc");

        handle(List.of(processor), List.of(), tx);

        DeviceEvent event = singleEvent();
        assertEquals(DeviceEventStage.ABORT, event.getStage());
        assertEquals("block", event.getDecision());
        assertEquals("www.youtube.com", event.getDomain());
    }

    @Test
    void forwardDecisionBlockWithoutFilterResultRecordsAbort() {
        StubTransaction tx = requestTransaction("https://blocked.example/resource");
        Session session = tx.getSession();
        when(session.popForwardDecision("https://blocked.example/resource")).thenReturn(Decision.BLOCK);

        handle(List.of(new ForwardDecisionProcessor()), List.of(), tx);

        DeviceEvent event = singleEvent();
        assertEquals(DeviceEventStage.ABORT, event.getStage());
        assertEquals("block", event.getDecision());
        assertEquals("blocked.example", event.getDomain());
    }

    @Test
    void malwareRedirectPolicyBlockRecordsAbort() {
        String url = "https://malware.org/latest.exe";
        Device device = mock(Device.class);
        when(device.isMalwareFilterEnabled()).thenReturn(true);
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(device);
        BaseURLs baseURLs = mock(BaseURLs.class);
        when(baseURLs.selectURLForPage(url)).thenReturn("https://eblocker.box/");
        MalwareFilterService malwareFilterService = mock(MalwareFilterService.class);
        when(malwareFilterService.isBlocked(url)).thenReturn(true);
        when(malwareFilterService.getMalwareByUrl(url)).thenReturn(List.of("unit"));
        when(malwareFilterService.getUrlFeedName()).thenReturn("Malware");
        FilterStatisticsService filterStatisticsService = mock(FilterStatisticsService.class);
        MalwareFilterProcessor processor = new MalwareFilterProcessor("malware-detected.html", baseURLs,
                deviceService, malwareFilterService, filterStatisticsService);
        StubTransaction tx = requestTransaction(url);

        handle(List.of(processor), List.of(), tx);

        DeviceEvent event = singleEvent();
        assertEquals(DeviceEventStage.ABORT, event.getStage());
        assertEquals("block", event.getDecision());
        assertEquals("malware.org", event.getDomain());
    }

    @Test
    void bpjmRedirectPolicyBlockRecordsAbort() {
        String url = "https://www.evil.org/index.html";
        BaseURLs baseURLs = mock(BaseURLs.class);
        when(baseURLs.selectURLForPage(url)).thenReturn("https://eblocker.box");
        BpjmFilterService bpjmFilterService = mock(BpjmFilterService.class);
        when(bpjmFilterService.isBlocked(url)).thenReturn(new BpjmFilterDecision(true, "evil.org", "index.html", 0));
        Device device = new Device();
        device.setOperatingUser(1);
        device.setAssignedUser(1);
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(device);
        UserProfileModule profile = mock(UserProfileModule.class);
        when(profile.isControlmodeUrls()).thenReturn(true);
        when(profile.getInaccessibleSitesPackages()).thenReturn(Set.of(500));
        when(profile.getId()).thenReturn(2);
        ParentalControlService parentalControlService = mock(ParentalControlService.class);
        when(parentalControlService.getProfile(2)).thenReturn(profile);
        UserModule user = mock(UserModule.class);
        when(user.getId()).thenReturn(1);
        when(user.getAssociatedProfileId()).thenReturn(2);
        UserService userService = mock(UserService.class);
        when(userService.getUserById(1)).thenReturn(user);
        BpjmFilterProcessor processor = new BpjmFilterProcessor(500, "/access-denied", baseURLs,
                bpjmFilterService, deviceService, parentalControlService, userService);
        Session session = mock(Session.class);
        when(session.getDeviceId()).thenReturn(DEVICE_ID);
        when(session.isWhatIfMode()).thenReturn(false);
        when(session.isPatternFiltersEnabled()).thenReturn(true);
        StubTransaction tx = requestTransaction(url, session);

        handle(List.of(processor), List.of(), tx);

        DeviceEvent event = singleEvent();
        assertEquals(DeviceEventStage.ABORT, event.getStage());
        assertEquals("block", event.getDecision());
        assertEquals("www.evil.org", event.getDomain());
    }

    @Test
    void httpsShieldDownloadProtectionResponseBlockRecordsAbort() {
        FeatureServiceSubscriber featureService = mock(FeatureServiceSubscriber.class);
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        BaseURLs baseURLs = mock(BaseURLs.class);
        when(baseURLs.matchesAny(anyString())).thenReturn(false);
        HttpsShieldMalwareScanner scanner = mock(HttpsShieldMalwareScanner.class);
        when(scanner.scan(any())).thenReturn(HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE);
        HttpsShieldDownloadProtectionResponseProcessor processor =
                new HttpsShieldDownloadProtectionResponseProcessor(featureService, baseURLs, scanner, 1024 * 1024);
        StubTransaction tx = requestTransaction("https://example.com/note.txt");
        TransactionProcessor responseProducer = t -> {
            FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK);
            response.headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain");
            t.setResponse(response);
            t.setContent(new StringBuilder("prefix " + EICAR + " suffix"));
            return false;
        };

        handle(List.of(responseProducer), List.of(processor), tx);

        DeviceEvent event = singleEvent();
        assertEquals(DeviceEventStage.ABORT, event.getStage());
        assertEquals("block", event.getDecision());
        assertEquals("example.com", event.getDomain());
        assertEquals(DeviceEventAvailability.MEASURED, result().getAvailability().stream()
                .filter(a -> a.getStage() == DeviceEventStage.ABORT)
                .findFirst().orElseThrow().getAvailability());
    }

    @Test
    void ignoredNoContentOnAllowedRequestDoesNotRecordAbort() {
        Filter filter = mock(Filter.class);
        FilterManager filterManager = mock(FilterManager.class);
        when(filterManager.getFilter(any(Category.class))).thenReturn(filter);
        Session session = mock(Session.class);
        when(session.getDeviceId()).thenReturn(DEVICE_ID);
        when(session.isWhatIfMode()).thenReturn(false);
        when(session.isPatternFiltersEnabled()).thenReturn(true);
        when(session.isBlockTrackings()).thenReturn(true);
        when(session.isBlockAds()).thenReturn(true);
        EBlockerFilterProcessor processor = new EBlockerFilterProcessor(filterManager,
                mock(TransactionCache.class), mock(DataSource.class), mock(FeatureServiceSubscriber.class),
                "/_check_/pattern-blocker");
        StubTransaction tx = requestTransaction("https://allowed.example/page", session);
        when(filter.filter(tx)).thenReturn(FilterResult.noContent(filter));

        handle(List.of(processor), List.of(), tx);

        DeviceEvent event = singleEvent();
        assertEquals(DeviceEventStage.CONNECT_TCP, event.getStage());
        assertTrue(result().getEvents().stream().noneMatch(e -> e.getStage() == DeviceEventStage.ABORT));
        assertEquals(DeviceEventAvailability.NO_DATA, result().getAvailability().stream()
                .filter(a -> a.getStage() == DeviceEventStage.ABORT)
                .findFirst().orElseThrow().getAvailability());
    }

    @Test
    void appliedNoContentStillRecordsAbort() {
        Filter filter = mock(Filter.class);
        FilterManager filterManager = mock(FilterManager.class);
        when(filterManager.getFilter(any(Category.class))).thenReturn(filter);
        Session session = mock(Session.class);
        when(session.getDeviceId()).thenReturn(DEVICE_ID);
        when(session.isWhatIfMode()).thenReturn(false);
        when(session.isPatternFiltersEnabled()).thenReturn(true);
        when(session.isBlockTrackings()).thenReturn(true);
        EBlockerFilterProcessor processor = new EBlockerFilterProcessor(filterManager,
                mock(TransactionCache.class), mock(DataSource.class), mock(FeatureServiceSubscriber.class),
                "/_check_/pattern-blocker");
        StubTransaction tx = requestTransaction("https://allowed.example/_check_/pattern-blocker", session);
        when(filter.filter(tx)).thenReturn(FilterResult.noContent(filter));

        handle(List.of(processor), List.of(), tx);

        DeviceEvent event = singleEvent();
        assertEquals(DeviceEventStage.ABORT, event.getStage());
        assertEquals("no_content", event.getDecision());
    }

    private void handle(List<TransactionProcessor> requestProcessors,
                        List<TransactionProcessor> responseProcessors,
                        StubTransaction tx) {
        TransactionProcessorsConfiguration configuration = mock(TransactionProcessorsConfiguration.class);
        when(configuration.getRequestProcessors()).thenReturn(requestProcessors);
        when(configuration.getResponseProcessors()).thenReturn(responseProcessors);
        TransactionHandler handler = new TransactionHandler(configuration, mock(TransactionRecorder.class),
                recorder, FatalErrorHandler.noOp());
        EmbeddedChannel channel = new EmbeddedChannel(handler);
        channel.writeInbound(tx);
        channel.finishAndReleaseAll();
    }

    private DeviceEventQueryResult result() {
        return recorder.queryEvents(run, 0, null, null, 100);
    }

    private DeviceEvent singleEvent() {
        DeviceEventQueryResult result = result();
        assertEquals(1, result.getEvents().size(), result.getEvents().toString());
        return result.getEvents().get(0);
    }

    private StubTransaction requestTransaction(String url) {
        Session session = mock(Session.class);
        when(session.getDeviceId()).thenReturn(DEVICE_ID);
        when(session.isWhatIfMode()).thenReturn(false);
        return requestTransaction(url, session);
    }

    private StubTransaction requestTransaction(String url, Session session) {
        DefaultFullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, url);
        StubTransaction tx = new StubTransaction(request, session);
        tx.setBaseUrl("https://eblocker.box");
        return tx;
    }

    private static final class StubTransaction extends AbstractTransaction {
        private FullHttpRequest req;
        private FullHttpResponse resp;

        StubTransaction(FullHttpRequest req, Session session) {
            super(true, false);
            this.req = req;
            setSession(session);
        }

        @Override
        public IpAddress getOriginalClientIP() {
            return IpAddress.parse("192.168.3.4");
        }

        @Override
        public boolean isPreview() {
            return false;
        }

        @Override
        public FullHttpRequest getRequest() {
            return req;
        }

        @Override
        public FullHttpResponse getResponse() {
            return resp;
        }

        @Override
        protected void doSetHttpRequest(FullHttpRequest httpRequest) {
            this.req = httpRequest;
        }

        @Override
        protected void doSetHttpResponse(FullHttpResponse httpResponse) {
            this.resp = httpResponse;
        }
    }
}
