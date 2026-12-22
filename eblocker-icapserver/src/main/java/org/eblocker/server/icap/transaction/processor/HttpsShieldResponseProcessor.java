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
import io.netty.handler.codec.http.FullHttpResponse;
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
 * Removes Set-Cookie headers from third-party responses in STRICT mode.
 * First-party responses, top-level document responses, previews and ignored/local
 * transactions are left untouched. Missing third-party context fails open.
 */
@RequireFeature(ProductFeature.PRO)
@Singleton
public class HttpsShieldResponseProcessor implements TransactionProcessor {

    private static final Logger log = LoggerFactory.getLogger(HttpsShieldResponseProcessor.class);

    private final FeatureService featureService;
    private final BaseURLs baseURLs;

    @Inject
    public HttpsShieldResponseProcessor(FeatureServiceSubscriber featureService, BaseURLs baseURLs) {
        this.featureService = featureService;
        this.baseURLs = baseURLs;
    }

    @Override
    public boolean process(Transaction transaction) {
        if (transaction == null || transaction.isRequest()) {
            return true;
        }
        HttpsShieldMode mode = featureService.getHttpsShieldMode();
        if (mode != HttpsShieldMode.STRICT) {
            return true;
        }
        if (HttpsShieldSupport.isExcluded(transaction, baseURLs)) {
            return true;
        }
        FullHttpResponse response = transaction.getResponse();
        if (response == null) {
            return true;
        }
        if (HttpsShieldSupport.isMainDocumentNavigation(transaction)) {
            return true;
        }
        if (!HttpsShieldSupport.isThirdParty(transaction)) {
            return true;
        }
        if (HttpsShieldSupport.removeHeaders(response.headers(), HttpsShieldSupport::isSetCookieHeader)) {
            log.debug("HTTPS shield removed Set-Cookie header from third-party response {}", transaction.getUrl());
            transaction.setHeadersChanged(true);
        }
        return true;
    }
}
