/*
 * Copyright 2025 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.icap.transaction;

import org.eblocker.server.icap.transaction.processor.AdBlockerProcessor;
import org.eblocker.server.icap.transaction.processor.BpjmFilterProcessor;
import org.eblocker.server.icap.transaction.processor.CustomDomainFilterWhitelistProcessor;
import org.eblocker.server.icap.transaction.processor.EBlockerFilterProcessor;
import org.eblocker.server.icap.transaction.processor.FinalizeProcessor;
import org.eblocker.server.icap.transaction.processor.ForwardDecisionProcessor;
import org.eblocker.server.icap.transaction.processor.IgnoreEBlockerProcessor;
import org.eblocker.server.icap.transaction.processor.MalwareFilterProcessor;
import org.eblocker.server.icap.transaction.processor.MalwarePatternFilterProcessor;
import org.eblocker.server.icap.transaction.processor.PatternFilterStatisticsProcessor;
import org.eblocker.server.icap.transaction.processor.RedirectFromSetupPageProcessor;
import org.eblocker.server.icap.transaction.processor.ReferrerRemoveProcessor;
import org.eblocker.server.icap.transaction.processor.RemoveTrackingParametersProcessor;
import org.eblocker.server.icap.transaction.processor.SessionProcessor;
import org.eblocker.server.icap.transaction.processor.SetBaseUrlProcessor;
import org.eblocker.server.icap.transaction.processor.SetDntHeaderProcessor;
import org.eblocker.server.icap.transaction.processor.SuccessfulSSLDetector;
import org.eblocker.server.icap.transaction.processor.TemporaryExceptionProcessor;
import org.eblocker.server.icap.transaction.processor.TrackingBlockerProcessor;
import org.eblocker.server.icap.transaction.processor.UserAgentSpoofProcessor;
import org.eblocker.server.icap.transaction.processor.CaptivePortalCheckProcessor;
import org.eblocker.server.icap.transaction.processor.CompressProcessor;
import org.eblocker.server.icap.transaction.processor.DecompressProcessor;
import org.eblocker.server.icap.transaction.processor.DomainWhiteListProcessor;
import org.eblocker.server.icap.transaction.processor.HtmlInjectionProcessor;
import org.eblocker.server.icap.transaction.processor.HttpsShieldDownloadProtectionResponseProcessor;
import org.eblocker.server.icap.transaction.processor.HttpsShieldMediaAdblockRequestProcessor;
import org.eblocker.server.icap.transaction.processor.HttpsShieldMediaAdblockResponseProcessor;
import org.eblocker.server.icap.transaction.processor.HttpsShieldRequestProcessor;
import org.eblocker.server.icap.transaction.processor.HttpsShieldResponseProcessor;
import org.eblocker.server.icap.transaction.processor.PageContextProcessor;
import org.eblocker.server.icap.transaction.processor.ResponseShortCutProcessor;
import org.eblocker.server.icap.transaction.processor.UpstreamTlsForwarderProcessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests some dependencies between processors (e.g. the order)
 */
class TransactionProcessorsModuleTest {
    private TransactionProcessorsModule module;
    private HtmlInjectionProcessor htmlInjection;
    private CaptivePortalCheckProcessor captivePortalCheck;
    private HttpsShieldRequestProcessor httpsShieldRequest;
    private HttpsShieldResponseProcessor httpsShieldResponse;
    private HttpsShieldMediaAdblockRequestProcessor mediaAdblockRequest;
    private HttpsShieldMediaAdblockResponseProcessor mediaAdblockResponse;
    private HttpsShieldDownloadProtectionResponseProcessor downloadProtectionResponse;
    private UpstreamTlsForwarderProcessor upstreamTlsForwarder;
    private ResponseShortCutProcessor responseShortCut;
    private PageContextProcessor pageContext;
    private DomainWhiteListProcessor domainWhiteList;
    private DecompressProcessor decompress;
    private CompressProcessor compress;

    @BeforeEach
    void setUp() {
        module = new TransactionProcessorsModule();
        htmlInjection = Mockito.mock(HtmlInjectionProcessor.class);
        captivePortalCheck = Mockito.mock(CaptivePortalCheckProcessor.class);
        httpsShieldRequest = Mockito.mock(HttpsShieldRequestProcessor.class);
        httpsShieldResponse = Mockito.mock(HttpsShieldResponseProcessor.class);
        mediaAdblockRequest = Mockito.mock(HttpsShieldMediaAdblockRequestProcessor.class);
        mediaAdblockResponse = Mockito.mock(HttpsShieldMediaAdblockResponseProcessor.class);
        downloadProtectionResponse = Mockito.mock(HttpsShieldDownloadProtectionResponseProcessor.class);
        upstreamTlsForwarder = Mockito.mock(UpstreamTlsForwarderProcessor.class);
        responseShortCut = Mockito.mock(ResponseShortCutProcessor.class);
        pageContext = Mockito.mock(PageContextProcessor.class);
        domainWhiteList = Mockito.mock(DomainWhiteListProcessor.class);
        decompress = Mockito.mock(DecompressProcessor.class);
        compress = Mockito.mock(CompressProcessor.class);
    }

    @Test
    void captivePortalCheckBeforeHtmlInjection() {
        List<TransactionProcessor> processors = module.getResponseProcessors(null, null, null, null, null,
                htmlInjection,
                null, null, null, null, null, null, null, null, null, null, null, null,
                captivePortalCheck, httpsShieldResponse, mediaAdblockResponse, downloadProtectionResponse);

        // The captive portal check processor must run before HTML injection:
        assertTrue(processors.indexOf(captivePortalCheck) < processors.indexOf(htmlInjection));
    }

    @Test
    void httpsShieldResponseRunsBeforeResponseShortCutAndAfterPageContext() {
        List<TransactionProcessor> processors = module.getResponseProcessors(null, null, null, domainWhiteList,
                null, htmlInjection, null, null, null, null, pageContext, responseShortCut,
                null, null, null, null, null, null, captivePortalCheck, httpsShieldResponse, mediaAdblockResponse,
                downloadProtectionResponse);

        assertTrue(processors.indexOf(pageContext) < processors.indexOf(httpsShieldResponse));
        assertTrue(processors.indexOf(domainWhiteList) < processors.indexOf(httpsShieldResponse));
        assertTrue(processors.indexOf(httpsShieldResponse) < processors.indexOf(responseShortCut));
        assertTrue(processors.indexOf(httpsShieldResponse) < processors.indexOf(htmlInjection));
    }

    @Test
    void httpsShieldRequestRunsBeforeUpstreamTlsForwarder() {
        List<TransactionProcessor> processors = module.getRequestProcessors(
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, upstreamTlsForwarder, null, null, null,
                httpsShieldRequest, mediaAdblockRequest, null);

        assertTrue(processors.indexOf(httpsShieldRequest) >= 0);
        assertTrue(processors.indexOf(httpsShieldRequest) < processors.indexOf(upstreamTlsForwarder));
        assertTrue(processors.indexOf(httpsShieldRequest) < processors.indexOf(mediaAdblockRequest));
        assertTrue(processors.indexOf(mediaAdblockRequest) < processors.indexOf(upstreamTlsForwarder));
    }

    @Test
    void temporaryExceptionRunsAfterMalwareBpjmAndBeforePatternHttpsAndForwardLayers() {
        AdBlockerProcessor adBlocker = Mockito.mock(AdBlockerProcessor.class);
        BpjmFilterProcessor bpjm = Mockito.mock(BpjmFilterProcessor.class);
        CustomDomainFilterWhitelistProcessor whitelist = Mockito.mock(CustomDomainFilterWhitelistProcessor.class);
        EBlockerFilterProcessor eBlocker = Mockito.mock(EBlockerFilterProcessor.class);
        FinalizeProcessor finalize = Mockito.mock(FinalizeProcessor.class);
        ForwardDecisionProcessor forward = Mockito.mock(ForwardDecisionProcessor.class);
        IgnoreEBlockerProcessor ignore = Mockito.mock(IgnoreEBlockerProcessor.class);
        MalwareFilterProcessor malware = Mockito.mock(MalwareFilterProcessor.class);
        MalwarePatternFilterProcessor malwarePattern = Mockito.mock(MalwarePatternFilterProcessor.class);
        PageContextProcessor pageContext = Mockito.mock(PageContextProcessor.class);
        PatternFilterStatisticsProcessor patternStats = Mockito.mock(PatternFilterStatisticsProcessor.class);
        RedirectFromSetupPageProcessor redirectSetup = Mockito.mock(RedirectFromSetupPageProcessor.class);
        ReferrerRemoveProcessor referrer = Mockito.mock(ReferrerRemoveProcessor.class);
        RemoveTrackingParametersProcessor removeTracking = Mockito.mock(RemoveTrackingParametersProcessor.class);
        SessionProcessor session = Mockito.mock(SessionProcessor.class);
        SetBaseUrlProcessor setBaseUrl = Mockito.mock(SetBaseUrlProcessor.class);
        SetDntHeaderProcessor setDnt = Mockito.mock(SetDntHeaderProcessor.class);
        TrackingBlockerProcessor tracking = Mockito.mock(TrackingBlockerProcessor.class);
        UpstreamTlsForwarderProcessor tlsForwarder = Mockito.mock(UpstreamTlsForwarderProcessor.class);
        UserAgentSpoofProcessor userAgent = Mockito.mock(UserAgentSpoofProcessor.class);
        SuccessfulSSLDetector sslDetector = Mockito.mock(SuccessfulSSLDetector.class);
        CaptivePortalCheckProcessor captivePortal = Mockito.mock(CaptivePortalCheckProcessor.class);
        HttpsShieldRequestProcessor httpsShield = Mockito.mock(HttpsShieldRequestProcessor.class);
        HttpsShieldMediaAdblockRequestProcessor mediaAdblock = Mockito.mock(HttpsShieldMediaAdblockRequestProcessor.class);
        TemporaryExceptionProcessor temporaryException = Mockito.mock(TemporaryExceptionProcessor.class);

        List<TransactionProcessor> processors = module.getRequestProcessors(
                adBlocker, bpjm, whitelist, eBlocker, finalize, forward, ignore, malware, malwarePattern,
                pageContext, patternStats, redirectSetup, referrer, removeTracking, session, setBaseUrl,
                setDnt, tracking, tlsForwarder, userAgent, sslDetector, captivePortal, httpsShield,
                mediaAdblock, temporaryException);

        int exceptionIndex = processors.indexOf(temporaryException);
        assertTrue(exceptionIndex >= 0);
        assertTrue(processors.indexOf(bpjm) < exceptionIndex);
        assertTrue(processors.indexOf(malware) < exceptionIndex);
        assertTrue(processors.indexOf(malwarePattern) < exceptionIndex);
        assertTrue(exceptionIndex < processors.indexOf(forward));
        assertTrue(exceptionIndex < processors.indexOf(eBlocker));
        assertTrue(exceptionIndex < processors.indexOf(adBlocker));
        assertTrue(exceptionIndex < processors.indexOf(tracking));
        assertTrue(exceptionIndex < processors.indexOf(httpsShield));
        assertTrue(exceptionIndex < processors.indexOf(tlsForwarder));
    }

    @Test
    void mediaAdblockResponseRunsAfterDecompressAndBeforeCompress() {
        List<TransactionProcessor> processors = module.getResponseProcessors(compress, null, decompress, null,
                null, htmlInjection, null, null, null, null, null, responseShortCut, null, null, null, null,
                null, null, captivePortalCheck, httpsShieldResponse, mediaAdblockResponse,
                downloadProtectionResponse);

        assertTrue(processors.indexOf(decompress) < processors.indexOf(mediaAdblockResponse));
        assertTrue(processors.indexOf(mediaAdblockResponse) < processors.indexOf(downloadProtectionResponse));
        assertTrue(processors.indexOf(downloadProtectionResponse) < processors.indexOf(compress));
        assertTrue(processors.indexOf(mediaAdblockResponse) < processors.indexOf(htmlInjection));
    }
}
