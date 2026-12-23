/*
 * Copyright 2026 eBlocker Open Source GmbH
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
package org.eblocker.server.icap.transaction.processor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import io.netty.handler.codec.http.FullHttpRequest;
import org.eblocker.registration.ProductFeature;
import org.eblocker.server.common.RequireFeature;
import org.eblocker.server.common.data.HttpsShieldMode;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.service.FeatureService;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.icap.transaction.TransactionProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Network-wide content/header blocker (HTTPS shield feature 1).
 * <ul>
 *     <li>STANDARD: blocks third-party scripts and removes fingerprinting headers.</li>
 *     <li>STRICT: additionally blocks third-party frames/XHR/fetch and removes third-party
 *     cookies from requests.</li>
 * </ul>
 * Existing eBlocker protections (referrer/DNT/tracking-parameter handling, user-agent spoofing,
 * content filters and filter lists) are not changed. Requests run before
 * {@code UpstreamTlsForwarderProcessor} so HTTP as well as bumped HTTPS traffic is covered.
 */
@RequireFeature(ProductFeature.PRO)
@Singleton
public class HttpsShieldRequestProcessor implements TransactionProcessor {

    private static final Logger log = LoggerFactory.getLogger(HttpsShieldRequestProcessor.class);

    private final FeatureService featureService;
    private final BaseURLs baseURLs;

    @Inject
    public HttpsShieldRequestProcessor(FeatureServiceSubscriber featureService, BaseURLs baseURLs) {
        this.featureService = featureService;
        this.baseURLs = baseURLs;
    }

    @Override
    public boolean process(Transaction transaction) {
        if (transaction == null || transaction.isResponse()) {
            return true;
        }
        HttpsShieldMode mode = getMode();
        if (mode == HttpsShieldMode.OFF) {
            return true;
        }
        if (HttpsShieldSupport.isExcluded(transaction, baseURLs)) {
            return true;
        }
        FullHttpRequest request = transaction.getRequest();
        if (request == null) {
            return true;
        }

        boolean thirdParty = HttpsShieldSupport.isThirdParty(transaction);
        HttpsShieldSupport.RequestKind requestKind = HttpsShieldSupport.classifyRequest(transaction);

        if (thirdParty && isBlockedByMode(mode, requestKind)) {
            if (HttpsShieldSupport.isTwitchAuthKpsdkRequest(transaction)) {
                log.debug("HTTPS shield allowing Twitch auth KPSDK request for {}", transaction.getUrl());
            } else if (HttpsShieldSupport.isFirstPartyAssetScriptRequest(transaction)) {
                log.debug("HTTPS shield allowing first-party asset script for {}", transaction.getUrl());
            } else {
                log.debug("HTTPS shield blocking third-party {} for {}", requestKind, transaction.getUrl());
                transaction.block();
                return false;
            }
        }

        boolean headersChanged = false;
        if (HttpsShieldSupport.removeHeaders(request.headers(), HttpsShieldSupport::isFingerprintHeader)) {
            headersChanged = true;
        }
        if (mode == HttpsShieldMode.STRICT
                && thirdParty
                && !HttpsShieldSupport.isMainDocumentNavigation(transaction)
                && HttpsShieldSupport.removeHeaders(request.headers(), HttpsShieldSupport::isCookieHeader)) {
            log.debug("HTTPS shield removed Cookie header from third-party request {}", transaction.getUrl());
            headersChanged = true;
        }
        if (headersChanged) {
            transaction.setHeadersChanged(true);
        }
        return true;
    }

    private HttpsShieldMode getMode() {
        HttpsShieldMode mode = featureService.getHttpsShieldMode();
        return mode != null ? mode : HttpsShieldMode.OFF;
    }

    private static boolean isBlockedByMode(HttpsShieldMode mode,
                                           HttpsShieldSupport.RequestKind requestKind) {
        if (mode == HttpsShieldMode.STANDARD) {
            return requestKind == HttpsShieldSupport.RequestKind.SCRIPT;
        }
        if (mode == HttpsShieldMode.STRICT) {
            return requestKind == HttpsShieldSupport.RequestKind.SCRIPT
                    || requestKind == HttpsShieldSupport.RequestKind.FRAME
                    || requestKind == HttpsShieldSupport.RequestKind.XHR_FETCH;
        }
        return false;
    }
}
