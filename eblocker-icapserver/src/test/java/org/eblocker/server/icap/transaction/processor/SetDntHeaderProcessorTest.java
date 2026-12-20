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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.icap.transaction.processor;

import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SetDntHeaderProcessorTest {

    private FeatureServiceSubscriber featureService;
    private SetDntHeaderProcessor processor;

    @BeforeEach
    public void setUp() {
        featureService = mock(FeatureServiceSubscriber.class);
        when(featureService.getDntHeaderState()).thenReturn(false);
        processor = new SetDntHeaderProcessor(featureService);
    }

    @Test
    public void stripsUnsupportedZstdOnHtmlDocumentEvenWhenDntIsDisabled() {
        FullHttpRequest request = request("gzip, deflate, br, zstd");
        request.headers().set("Sec-Fetch-Dest", "document");
        Transaction transaction = transaction(request, "text/html,application/xhtml+xml");

        processor.process(transaction);

        Assertions.assertEquals("gzip, deflate, br", request.headers().get("Accept-Encoding"));
        verify(transaction).setHeadersChanged(true);
        verify(transaction, never()).setComplete(true);
    }

    @Test
    public void stripsZstdForIframeAndFrameDestinations() {
        for (String dest : new String[]{ "iframe", "frame" }) {
            FullHttpRequest request = request("gzip, br, zstd");
            request.headers().set("Sec-Fetch-Dest", dest);
            Transaction transaction = transaction(request, "image/avif,*/*");

            processor.process(transaction);

            Assertions.assertEquals("gzip, br", request.headers().get("Accept-Encoding"));
            verify(transaction).setHeadersChanged(true);
        }
    }

    @Test
    public void stripsZstdWhenAcceptContainsHtmlWithoutSecFetchDest() {
        FullHttpRequest request = request("gzip, deflate, br, zstd");
        Transaction transaction = transaction(request, "text/html;q=0.9, */*;q=0.8");

        processor.process(transaction);

        Assertions.assertEquals("gzip, deflate, br", request.headers().get("Accept-Encoding"));
        verify(transaction).setHeadersChanged(true);
    }

    @Test
    public void leavesNonHtmlRequestUntouched() {
        FullHttpRequest request = request("gzip, deflate, br, zstd");
        request.headers().set("Sec-Fetch-Dest", "image");
        Transaction transaction = transaction(request, "image/avif,image/webp,*/*");

        processor.process(transaction);

        Assertions.assertEquals("gzip, deflate, br, zstd", request.headers().get("Accept-Encoding"));
        verify(transaction, never()).setHeadersChanged(anyBoolean());
    }

    @Test
    public void fallsBackToSupportedEncodingsWhenOnlyZstdWasAccepted() {
        FullHttpRequest request = request("zstd");
        request.headers().set("Sec-Fetch-Dest", "document");
        Transaction transaction = transaction(request, "text/html");

        processor.process(transaction);

        Assertions.assertEquals("gzip, deflate, br", request.headers().get("Accept-Encoding"));
        verify(transaction).setHeadersChanged(true);
    }

    @Test
    public void stripsZstdCaseInsensitivelyAndPreservesParametersOfOtherEncodings() {
        FullHttpRequest request = request("gzip;q=1.0, ZSTD;q=0.8, br");
        request.headers().set("Sec-Fetch-Dest", "document");
        Transaction transaction = transaction(request, "text/html");

        processor.process(transaction);

        Assertions.assertEquals("gzip;q=1.0, br", request.headers().get("Accept-Encoding"));
        verify(transaction).setHeadersChanged(true);
    }

    @Test
    public void leavesRequestsWithoutZstdOrWithoutRequestUntouched() {
        FullHttpRequest request = request("gzip, deflate, br");
        request.headers().set("Sec-Fetch-Dest", "document");
        Transaction transaction = transaction(request, "text/html");

        processor.process(transaction);

        Assertions.assertEquals("gzip, deflate, br", request.headers().get("Accept-Encoding"));
        verify(transaction, never()).setHeadersChanged(anyBoolean());

        Transaction responseTransaction = mock(Transaction.class);
        when(responseTransaction.isResponse()).thenReturn(true);
        FullHttpRequest responseRequest = request("gzip, deflate, br, zstd");
        responseRequest.headers().set("Sec-Fetch-Dest", "document");
        when(responseTransaction.getRequest()).thenReturn(responseRequest);
        processor.process(responseTransaction);
        Assertions.assertEquals("gzip, deflate, br, zstd", responseRequest.headers().get("Accept-Encoding"));
    }

    @Test
    public void stillSetsDntWhenEnabledAndStripsZstd() {
        when(featureService.getDntHeaderState()).thenReturn(true);
        FullHttpRequest request = request("gzip, deflate, br, zstd");
        request.headers().set("Sec-Fetch-Dest", "document");
        Transaction transaction = transaction(request, "text/html");

        processor.process(transaction);

        Assertions.assertEquals("gzip, deflate, br", request.headers().get("Accept-Encoding"));
        Assertions.assertEquals("1", request.headers().get("DNT"));
        verify(transaction, atLeastOnce()).setHeadersChanged(true);
        verify(transaction).setComplete(true);
    }

    private FullHttpRequest request(String acceptEncoding) {
        FullHttpRequest request = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "https://example.com/");
        request.headers().set("Accept-Encoding", acceptEncoding);
        return request;
    }

    private Transaction transaction(FullHttpRequest request, String accept) {
        Transaction transaction = mock(Transaction.class);
        when(transaction.isResponse()).thenReturn(false);
        when(transaction.getRequest()).thenReturn(request);
        when(transaction.getAccept()).thenReturn(accept);
        return transaction;
    }
}
