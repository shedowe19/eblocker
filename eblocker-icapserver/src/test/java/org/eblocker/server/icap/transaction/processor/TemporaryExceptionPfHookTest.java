package org.eblocker.server.icap.transaction.processor;

import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.DefaultHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.registration.ProductFeature;
import org.eblocker.server.common.diagnostics.DeviceAnalysisException;
import org.eblocker.server.common.diagnostics.DeviceAnalysisExceptionStatus;
import org.eblocker.server.common.diagnostics.TemporaryExceptionService;
import org.eblocker.server.common.blacklist.BlockedDomainLog;
import org.eblocker.server.common.blacklist.CollectionFilter;
import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.blacklist.DomainBlockingService;
import org.eblocker.server.common.blacklist.RequestHandler;
import org.eblocker.server.common.data.AccessRestriction;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.FilterMode;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.UserProfileModule;
import org.eblocker.server.common.data.parentalcontrol.Category;
import org.eblocker.server.common.data.parentalcontrol.ParentalControlFilterMetaData;
import org.eblocker.server.common.malware.MalwareFilterService;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.recorder.FilterDecisionRecorder;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.service.DomainRecordingService;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.http.service.AccessDeniedRequestHandler;
import org.eblocker.server.http.service.CentralDomainRuleService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ParentalControlAccessRestrictionsService;
import org.eblocker.server.http.service.ParentalControlFilterListsService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.ProductInfoService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.icap.filter.Filter;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.icap.filter.FilterResult;
import org.eblocker.server.icap.filter.bpjm.BpjmFilterDecision;
import org.eblocker.server.icap.filter.bpjm.BpjmFilterService;
import org.eblocker.server.icap.transaction.AbstractTransaction;
import org.eblocker.server.icap.transaction.TransactionProcessor;
import org.eblocker.server.icap.transaction.processor.AdBlockerProcessor;
import org.eblocker.server.icap.transaction.processor.BpjmFilterProcessor;
import org.eblocker.server.icap.transaction.processor.FinalizeProcessor;
import org.eblocker.server.icap.transaction.processor.MalwareFilterProcessor;
import org.eblocker.server.icap.transaction.processor.TemporaryExceptionProcessor;
import org.eblocker.server.icap.transaction.processor.filter.PatternBlockerUtils;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TemporaryExceptionPfHookTest {

    private static final String DEVICE_ID = "device-pf-1";
    private static final String OTHER_DEVICE_ID = "device-pf-2";
    private static final String DEVICE_IP = "10.10.10.99";
    private static final String OTHER_DEVICE_IP = "10.10.10.100";
    private static final String TARGET = "blocked.example";
    private static final String OTHER_TARGET = "other-blocked.example";

    @Test
    void domainBlockingServiceExemptsExactTargetOnRunDeviceOnlyUntilExpiry() {
        PfEnvironment env = new PfEnvironment();
        assertTrue(env.blocking.isBlocked(env.device, TARGET).isBlocked());
        assertTrue(env.blocking.isBlocked(env.device, OTHER_TARGET).isBlocked());
        assertFalse(env.blocking.isBlocked(env.device, "allowed.example").isBlocked());
        reset(env.domainBlacklistService);

        env.activate(DEVICE_ID, TARGET);
        assertFalse(env.blocking.isBlocked(env.device, TARGET).isBlocked());
        assertFalse(env.blocking.isBlocked(env.device, "BLOCKED.EXAMPLE.").isBlocked());
        verifyNoInteractions(env.domainBlacklistService);
        // exact normalized target only; subdomain, other target and other device remain blocked
        assertTrue(env.blocking.isBlocked(env.device, "sub." + TARGET).isBlocked());
        assertTrue(env.blocking.isBlocked(env.device, OTHER_TARGET).isBlocked());
        assertTrue(env.blocking.isBlocked(env.otherDevice, TARGET).isBlocked());

        env.clock.advanceSeconds(61);
        assertTrue(env.blocking.isBlocked(env.device, TARGET).isBlocked());
    }

    @Test
    void squidAclRequestHandlerHonorsExceptionForDnsHttpAndSniAndExpires() {
        PfEnvironment env = new PfEnvironment();
        RequestHandler handler = new RequestHandler(env.blockedDomainLog, env.blocking, env.deviceService,
                env.filterStatisticsService, env.domainRecordingService);
        EmbeddedChannel channel = new EmbeddedChannel(handler);
        try {
            String blocked = request(channel, DEVICE_IP + " http " + TARGET + " -");
            assertTrue(blocked.startsWith("OK message="), blocked);
            verify(env.domainRecordingService).log(env.device, TARGET, true, false);
            verify(env.blockedDomainLog).addEntry(eq(DEVICE_ID), eq(".blocked.example"), any(Integer.class));

            reset(env.blockedDomainLog, env.domainRecordingService, env.filterStatisticsService);
            env.activate(DEVICE_ID, TARGET);
            assertEquals("ERR", request(channel, DEVICE_IP + " dns " + TARGET + " -"));
            assertEquals("ERR", request(channel, DEVICE_IP + " http " + TARGET + " -"));
            assertEquals("ERR", request(channel, DEVICE_IP + " https - " + TARGET));
            verify(env.domainRecordingService, org.mockito.Mockito.times(3)).log(env.device, TARGET, false, false);
            verifyNoInteractions(env.blockedDomainLog, env.filterStatisticsService);

            String subBlocked = request(channel, DEVICE_IP + " http sub." + TARGET + " -");
            assertTrue(subBlocked.startsWith("OK message="), subBlocked);
            String otherDeviceBlocked = request(channel, OTHER_DEVICE_IP + " http " + TARGET + " -");
            assertTrue(otherDeviceBlocked.startsWith("OK message="), otherDeviceBlocked);

            env.clock.advanceSeconds(61);
            String afterExpiry = request(channel, DEVICE_IP + " http " + TARGET + " -");
            assertTrue(afterExpiry.startsWith("OK message="), afterExpiry);
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void accessDeniedPathHonorsExceptionButStillEnforcesAccessRestrictions() {
        PfEnvironment env = new PfEnvironment();
        ParentalControlAccessRestrictionsService restrictions = mock(ParentalControlAccessRestrictionsService.class);
        when(restrictions.isAccessPermitted(env.device)).thenReturn(true);
        when(restrictions.getAccessRestrictions(env.device)).thenReturn(List.of(AccessRestriction.TIME_FRAME));
        SessionStore sessionStore = mock(SessionStore.class);
        Session session = mock(Session.class);
        when(sessionStore.getSession(any())).thenReturn(session);
        AccessDeniedRequestHandler handler = new AccessDeniedRequestHandler(env.baseUrls, env.deviceService,
                env.blocking, mock(MalwareFilterService.class), env.filterListsService, restrictions,
                sessionStore, env.userService, "/pc.html", "/ads.html", "/malware.html", "/whitelisted.html");

        HttpResponse blocked = accessDeniedRequest(handler, env, "/play");
        assertEquals(HttpResponseStatus.OK, blocked.status());
        assertTrue(content(blocked).contains("/ads.html"), content(blocked));

        env.activate(DEVICE_ID, TARGET);
        HttpResponse allowed = accessDeniedRequest(handler, env, "/play");
        assertEquals(HttpResponseStatus.SEE_OTHER, allowed.status());
        assertNotNull(allowed.headers().get("Location"));
        assertTrue(allowed.headers().get("Location").contains("/whitelisted.html"),
                allowed.headers().get("Location"));

        when(restrictions.isAccessPermitted(env.device)).thenReturn(false);
        HttpResponse restricted = accessDeniedRequest(handler, env, "/play");
        assertEquals(HttpResponseStatus.OK, restricted.status());
        assertTrue(content(restricted).contains("/pc.html"), content(restricted));
        assertTrue(content(restricted).contains("restrictions=TIME_FRAME"), content(restricted));
        assertFalse(content(restricted).contains("/whitelisted.html"), content(restricted));

        env.clock.advanceSeconds(61);
        when(restrictions.isAccessPermitted(env.device)).thenReturn(true);
        HttpResponse expired = accessDeniedRequest(handler, env, "/play");
        assertEquals(HttpResponseStatus.OK, expired.status());
        assertTrue(content(expired).contains("/ads.html"), content(expired));
    }

    @Test
    void patternHttpHttpsAndQuicViaIcapHonorExceptionAndRecordPassedAllowed() {
        PfEnvironment env = new PfEnvironment();
        env.device.setFilterAdsEnabled(true);
        env.activate(DEVICE_ID, TARGET);

        FilterManager filterManager = mock(FilterManager.class);
        Filter blockingFilter = mock(Filter.class);
        when(filterManager.getFilter(org.eblocker.server.icap.filter.Category.ADS)).thenReturn(blockingFilter);
        when(blockingFilter.filter(any())).thenReturn(FilterResult.block(blockingFilter));

        PatternBlockerUtils patternBlockerUtils = new PatternBlockerUtils(false, env.deviceService,
                env.blockedDomainLog, env.filterStatisticsService, env.domainRecordingService);
        AdBlockerProcessor adBlocker = new AdBlockerProcessor(filterManager, patternBlockerUtils, env.deviceService);
        FinalizeProcessor finalizeProcessor = new FinalizeProcessor(patternBlockerUtils);
        TemporaryExceptionProcessor exceptionProcessor = new TemporaryExceptionProcessor(env.exceptions);
        List<TransactionProcessor> chain = List.of(exceptionProcessor, adBlocker, finalizeProcessor);

        Session session = session(DEVICE_ID, true);
        List<String> urls = List.of(
                "http://" + TARGET + "/play",
                "https://" + TARGET + "/play?token=SECRET_QUERY",
                "https://" + TARGET + ":443/play");
        for (String url : urls) {
            StubTransaction tx = new StubTransaction(url, session);
            runChain(chain, tx);
            assertEquals(Decision.PASS, tx.getDecision(), url);
            assertNotNull(tx.getFilterResult());
            assertEquals("temporary-exception", tx.getFilterResult().getDecider().getDefinition());
        }
        verify(blockingFilter, never()).filter(any());
        verify(env.domainRecordingService, org.mockito.Mockito.times(3)).log(env.device, TARGET, false, true);
        verifyNoInteractions(env.blockedDomainLog);

        // after expiry the normal pattern block applies again (PF recording shows blocked)
        env.clock.advanceSeconds(61);
        StubTransaction afterExpiry = new StubTransaction(urls.get(1), session);
        boolean completed = runChain(chain, afterExpiry);
        assertFalse(completed);
        verify(blockingFilter).filter(afterExpiry);
        verify(env.domainRecordingService).log(env.device, TARGET, true, true);
    }

    @Test
    void temporaryExceptionProcessorCoversHttpHttpsAndQuicViaIcapExactTargetAndDevice() {
        PfEnvironment env = new PfEnvironment();
        env.activate(DEVICE_ID, TARGET);
        TemporaryExceptionProcessor processor = new TemporaryExceptionProcessor(env.exceptions);
        Session matchingSession = session(DEVICE_ID, true);
        for (String url : List.of(
                "http://" + TARGET + "/",
                "https://" + TARGET + "/play",
                "https://" + TARGET + ":443/play")) {
            StubTransaction tx = new StubTransaction(url, matchingSession);
            assertTrue(processor.process(tx));
            assertEquals(Decision.PASS, tx.getDecision(), url);
            assertEquals("temporary-exception", tx.getFilterResult().getDecider().getDefinition());
            assertNotNull(tx.getAllowRule());
            assertEquals("exception", tx.getAllowRule().getType());
            assertEquals("exc-" + DEVICE_ID, tx.getAllowRule().getRuleId());
            assertNull(tx.getAllowRuleScope());
        }
        Session otherDevice = session(OTHER_DEVICE_ID, true);
        StubTransaction otherDeviceTx = new StubTransaction("https://" + TARGET + "/play", otherDevice);
        assertTrue(processor.process(otherDeviceTx));
        assertEquals(Decision.NO_DECISION, otherDeviceTx.getDecision());
        StubTransaction otherTargetTx = new StubTransaction("https://other.example/play", matchingSession);
        assertTrue(processor.process(otherTargetTx));
        assertEquals(Decision.NO_DECISION, otherTargetTx.getDecision());
        StubTransaction subdomainTx = new StubTransaction("https://sub." + TARGET + "/play", matchingSession);
        assertTrue(processor.process(subdomainTx));
        assertEquals(Decision.NO_DECISION, subdomainTx.getDecision());

        env.clock.advanceSeconds(61);
        StubTransaction expired = new StubTransaction("https://" + TARGET + "/play", matchingSession);
        assertTrue(processor.process(expired));
        assertEquals(Decision.NO_DECISION, expired.getDecision());
    }

    @Test
    void patternPassUnderTemporaryExceptionRecordsExceptionProvenanceInDecisionRecorder() {
        PfEnvironment env = new PfEnvironment();
        env.device.setFilterAdsEnabled(true);
        env.device.setDomainRecordingEnabled(true);
        env.activate(DEVICE_ID, TARGET);

        FilterManager filterManager = mock(FilterManager.class);
        Filter blockingFilter = mock(Filter.class);
        when(filterManager.getFilter(org.eblocker.server.icap.filter.Category.ADS)).thenReturn(blockingFilter);
        when(blockingFilter.filter(any())).thenReturn(FilterResult.block(blockingFilter));

        FilterDecisionRecorder decisionRecorder = mock(FilterDecisionRecorder.class);
        PatternBlockerUtils patternBlockerUtils = new PatternBlockerUtils(false, env.deviceService,
                env.blockedDomainLog, env.filterStatisticsService, env.domainRecordingService,
                filterManager, env.userService, null, decisionRecorder);
        AdBlockerProcessor adBlocker = new AdBlockerProcessor(filterManager, patternBlockerUtils, env.deviceService);
        FinalizeProcessor finalizeProcessor = new FinalizeProcessor(patternBlockerUtils);
        TemporaryExceptionProcessor exceptionProcessor = new TemporaryExceptionProcessor(env.exceptions);
        List<TransactionProcessor> chain = List.of(exceptionProcessor, adBlocker, finalizeProcessor);

        Session session = session(DEVICE_ID, true);
        StubTransaction tx = new StubTransaction("https://" + TARGET + "/play?token=SECRET_QUERY", session);
        runChain(chain, tx);
        assertEquals(Decision.PASS, tx.getDecision());
        org.mockito.ArgumentCaptor<DeviceEventRule> ruleCaptor =
                org.mockito.ArgumentCaptor.forClass(DeviceEventRule.class);
        verify(decisionRecorder, org.mockito.Mockito.times(1)).recordDecision(eq(DEVICE_ID), eq(TARGET),
                eq("PATTERN"), eq("allowed"), ruleCaptor.capture(), eq((String) null), eq("pattern"));
        assertEquals("exception", ruleCaptor.getValue().getType());
        assertEquals("exc-" + DEVICE_ID, ruleCaptor.getValue().getRuleId());
        assertTrue(ruleCaptor.getValue().getListId() == null);
        verifyNoInteractions(env.blockedDomainLog);
        verify(blockingFilter, never()).filter(any());
    }

    @Test
    void malwareBpjmAndHttpsShieldAreNotOverriddenByTemporaryException() {
        PfEnvironment env = new PfEnvironment();
        env.activate(DEVICE_ID, TARGET);
        assertTrue(env.exceptions.isExempt(DEVICE_ID, TARGET));
        TemporaryExceptionProcessor exceptionProcessor = new TemporaryExceptionProcessor(env.exceptions);
        Session session = session(DEVICE_ID, true);

        // Malware URL filter runs before the exception processor and still blocks
        env.device.setMalwareFilterEnabled(true);
        String malwareUrl = "https://" + TARGET + "/malware.bin";
        MalwareFilterService malwareService = mock(MalwareFilterService.class);
        when(malwareService.isBlocked(malwareUrl)).thenReturn(true);
        when(malwareService.getMalwareByUrl(malwareUrl)).thenReturn(List.of("test-malware"));
        when(malwareService.getUrlFeedName()).thenReturn("Malware feed");
        MalwareFilterProcessor malwareProcessor = new MalwareFilterProcessor("/malware.html", env.baseUrls,
                env.deviceService, malwareService, env.filterStatisticsService);
        StubTransaction malwareTx = new StubTransaction(malwareUrl, session);
        assertFalse(runChain(List.of(malwareProcessor, exceptionProcessor), malwareTx));
        assertEquals(Decision.BLOCK, malwareTx.getDecision());
        assertEquals("block", malwareTx.getAbortReason());
        assertNotNull(malwareTx.getResponse());
        assertEquals(Decision.BLOCK, malwareTx.getDecision());

        // BPJM runs before the exception processor and still blocks
        env.profile.setControlmodeUrls(true);
        env.profile.setInaccessibleSitesPackages(Set.of(500));
        String bpjmUrl = "https://" + TARGET + "/play";
        BpjmFilterService bpjmService = mock(BpjmFilterService.class);
        when(bpjmService.isBlocked(bpjmUrl)).thenReturn(new BpjmFilterDecision(true, TARGET, "/play", 0));
        BpjmFilterProcessor bpjmProcessor = new BpjmFilterProcessor(500, "/pc.html", env.baseUrls, bpjmService,
                env.deviceService, env.parentalControlService, env.userService);
        StubTransaction bpjmTx = new StubTransaction(bpjmUrl, session);
        assertFalse(runChain(List.of(bpjmProcessor, exceptionProcessor), bpjmTx));
        assertEquals(Decision.BLOCK, bpjmTx.getDecision());
        assertEquals("block", bpjmTx.getAbortReason());
        assertNotNull(bpjmTx.getResponse());

        // HTTPS Shield response content protection remains independent of the exception
        FeatureServiceSubscriber featureService = mock(FeatureServiceSubscriber.class);
        when(featureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STANDARD);
        org.eblocker.server.icap.transaction.processor.HttpsShieldMalwareScanner scanner =
                mock(org.eblocker.server.icap.transaction.processor.HttpsShieldMalwareScanner.class);
        when(scanner.scan(any())).thenReturn(
                org.eblocker.server.icap.transaction.processor.HttpsShieldMalwareScanner.ScanResult.UNAVAILABLE);
        StubTransaction shieldTx = new StubTransaction("https://" + TARGET + "/note.txt", session);
        io.netty.handler.codec.http.FullHttpResponse shieldResponse =
                new io.netty.handler.codec.http.DefaultFullHttpResponse(
                        io.netty.handler.codec.http.HttpVersion.HTTP_1_1,
                        io.netty.handler.codec.http.HttpResponseStatus.OK);
        shieldResponse.headers().set("Content-Type", "text/plain");
        shieldTx.setResponse(shieldResponse);
        shieldTx.setContent(new StringBuilder("prefix X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H* suffix"));
        org.eblocker.server.icap.transaction.processor.HttpsShieldDownloadProtectionResponseProcessor shield =
                new org.eblocker.server.icap.transaction.processor.HttpsShieldDownloadProtectionResponseProcessor(
                        featureService, env.baseUrls, scanner, 1024 * 1024);
        assertTrue(env.exceptions.isExempt(DEVICE_ID, TARGET));
        assertFalse(shield.process(shieldTx));
        assertEquals("block", shieldTx.getAbortReason());
        assertNotNull(shieldTx.getResponse());
    }

    private static boolean runChain(List<TransactionProcessor> processors, StubTransaction tx) {
        boolean completed = true;
        for (TransactionProcessor processor : processors) {
            if (!processor.process(tx)) {
                completed = false;
                break;
            }
        }
        return completed;
    }

    private static Session session(String deviceId, boolean patternFiltersEnabled) {
        Session session = mock(Session.class);
        when(session.getDeviceId()).thenReturn(deviceId);
        when(session.isPatternFiltersEnabled()).thenReturn(patternFiltersEnabled);
        when(session.isBlockAds()).thenReturn(true);
        when(session.isBlockTrackings()).thenReturn(true);
        when(session.isWhatIfMode()).thenReturn(false);
        when(session.getShortId()).thenReturn("test-session");
        when(session.popForwardDecision(anyString())).thenReturn(Decision.NO_DECISION);
        return session;
    }

    private static String request(EmbeddedChannel channel, String line) {
        channel.writeInbound(line);
        channel.checkException();
        String response = channel.readOutbound();
        if (response == null) {
            return null;
        }
        return response.endsWith("\n") ? response.substring(0, response.length() - 1) : response;
    }

    private static HttpResponse accessDeniedRequest(AccessDeniedRequestHandler handler, PfEnvironment env,
                                                    String uri) {
        DefaultHttpRequest request = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, uri);
        request.headers().set("Host", TARGET);
        EmbeddedChannel channel = new EmbeddedChannel(handler) {
            @Override
            protected SocketAddress remoteAddress0() {
                return new InetSocketAddress(DEVICE_IP, 12345);
            }
        };
        try {
            channel.writeInbound(request);
            channel.checkException();
            return channel.readOutbound();
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    private static String content(HttpResponse response) {
        if (response instanceof FullHttpResponse) {
            return ((FullHttpResponse) response).content().toString(StandardCharsets.UTF_8);
        }
        return response instanceof io.netty.buffer.ByteBuf ? ((io.netty.buffer.ByteBuf) response).toString(StandardCharsets.UTF_8) : "";
    }

    private static final class PfEnvironment {
        final MutableClock clock = new MutableClock(Instant.parse("2026-12-31T10:00:00Z"));
        final TemporaryExceptionService exceptions = new TemporaryExceptionService(clock);
        final Device device = device(DEVICE_ID, DEVICE_IP);
        final Device otherDevice = device(OTHER_DEVICE_ID, OTHER_DEVICE_IP);
        final DeviceService deviceService = mock(DeviceService.class);
        final DomainBlacklistService domainBlacklistService = mock(DomainBlacklistService.class);
        final EblockerDnsServer dnsServer = mock(EblockerDnsServer.class);
        final ParentalControlService parentalControlService = mock(ParentalControlService.class);
        final ParentalControlFilterListsService filterListsService = mock(ParentalControlFilterListsService.class);
        final ProductInfoService productInfoService = mock(ProductInfoService.class);
        final SquidConfigController squidConfigController = mock(SquidConfigController.class);
        final SslService sslService = mock(SslService.class);
        final UserService userService = mock(UserService.class);
        final CentralDomainRuleService centralDomainRuleService = mock(CentralDomainRuleService.class);
        final BlockedDomainLog blockedDomainLog = mock(BlockedDomainLog.class);
        final FilterStatisticsService filterStatisticsService = mock(FilterStatisticsService.class);
        final DomainRecordingService domainRecordingService = mock(DomainRecordingService.class);
        final BaseURLs baseUrls = mock(BaseURLs.class);
        final UserProfileModule profile = new UserProfileModule(0, null, null, null, null, null, null,
                Collections.emptySet(), Collections.emptySet(),
                UserProfileModule.InternetAccessRestrictionMode.NONE, null, null, null, false, null);
        final DomainBlockingService blocking;

        PfEnvironment() {
            UserModule user = new UserModule(1, 0, "user-1", null, null, null, false, null,
                    Collections.emptyMap(), null, 3, null);
            when(userService.getUserById(1)).thenReturn(user);
            when(parentalControlService.getProfile(0)).thenReturn(profile);
            ParentalControlFilterMetaData metadata = new ParentalControlFilterMetaData(3, null, null,
                    Category.CUSTOM, null, null, null, "domainblacklist/string", null, false, false,
                    null, null, null);
            when(filterListsService.getParentalControlFilterMetaData()).thenReturn(List.of(metadata));
            when(filterListsService.getParentalControlFilterMetaData(3)).thenReturn(metadata);
            when(domainBlacklistService.getFilter(3)).thenReturn(new CollectionFilter<>(3, Set.of(
                    TARGET, "." + TARGET, OTHER_TARGET, "." + OTHER_TARGET)));
            when(productInfoService.hasFeature(ProductFeature.PRO)).thenReturn(true);
            when(productInfoService.hasFeature(ProductFeature.FAM)).thenReturn(false);
            when(dnsServer.isEnabled()).thenReturn(true);
            when(sslService.isSslEnabled()).thenReturn(true);
            when(centralDomainRuleService.resolveRulesForDevice(any())).thenReturn(Collections.emptyList());
            when(deviceService.getDeviceById(DEVICE_ID)).thenReturn(device);
            when(deviceService.getDeviceById(OTHER_DEVICE_ID)).thenReturn(otherDevice);
            when(deviceService.getDeviceByIp(IpAddress.parse(DEVICE_IP))).thenReturn(device);
            when(deviceService.getDeviceByIp(IpAddress.parse(OTHER_DEVICE_IP))).thenReturn(otherDevice);
            when(deviceService.getDevices(false)).thenReturn(List.of(device, otherDevice));
            when(baseUrls.selectURLForPage(anyString())).thenReturn("https://eblocker.box");
            when(baseUrls.matchesAny(anyString())).thenReturn(false);
            blocking = new DomainBlockingService("192.168.254.254", false, deviceService, domainBlacklistService,
                    dnsServer, parentalControlService, filterListsService, productInfoService, squidConfigController,
                    sslService, userService, centralDomainRuleService, exceptions);
        }

        void activate(String deviceId, String target) {
            DeviceAnalysisException exception = new DeviceAnalysisException();
            exception.setId("exc-" + deviceId);
            exception.setRunId("run-" + deviceId);
            exception.setDeviceId(deviceId);
            exception.setTarget(target);
            exception.setCreatedAt(clock.instant());
            exception.setEndsAt(clock.instant().plusSeconds(60));
            exception.setStatus(DeviceAnalysisExceptionStatus.ACTIVE);
            assertTrue(exceptions.activate(exception));
        }

        private static Device device(String id, String ip) {
            Device device = new Device();
            device.setId(id);
            device.setIpAddresses(List.of(IpAddress.parse(ip)));
            device.setOperatingUser(1);
            device.setEnabled(true);
            device.setFilterMode(FilterMode.PLUG_AND_PLAY);
            return device;
        }
    }

    private static final class StubTransaction extends AbstractTransaction {
        private FullHttpRequest req;
        private FullHttpResponse resp;

        StubTransaction(String url, Session session, String... headerPairs) {
            super(true, false);
            DefaultFullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, url);
            for (int i = 0; i + 1 < headerPairs.length; i += 2) {
                request.headers().set(headerPairs[i], headerPairs[i + 1]);
            }
            this.req = request;
            setSession(session);
            setBaseUrl("https://eblocker.box");
        }

        @Override
        public IpAddress getOriginalClientIP() {
            return IpAddress.parse(DEVICE_IP);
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

    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
