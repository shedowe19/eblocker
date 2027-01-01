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
