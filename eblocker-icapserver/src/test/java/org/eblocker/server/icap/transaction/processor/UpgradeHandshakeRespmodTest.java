/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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

import ch.mimo.netty.handler.codec.icap.DefaultIcapRequest;
import ch.mimo.netty.handler.codec.icap.IcapHeaders;
import ch.mimo.netty.handler.codec.icap.IcapMethod;
import ch.mimo.netty.handler.codec.icap.IcapRequest;
import ch.mimo.netty.handler.codec.icap.IcapResponse;
import ch.mimo.netty.handler.codec.icap.IcapResponseStatus;
import ch.mimo.netty.handler.codec.icap.IcapVersion;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.CompressionMode;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.icap.ch.mimo.icap.IcapResponseHandler;
import org.eblocker.server.icap.ch.mimo.icap.IcapTransaction;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Regression tests for RESPMOD of HTTP/3 extended CONNECT handshakes
 * (WebSocket 101 mapped to HTTP/3 200, WebTransport 2xx): an unchanged empty
 * handshake response must stay "not modified" (ICAP 204), otherwise the QUIC
 * proxy correctly treats ICAP 200 as a replacement response and never starts
 * the tunnel.
 */
public class UpgradeHandshakeRespmodTest {

    private DecompressProcessor decompressProcessor;
    private CompressProcessor compressProcessor;
    private Session session;

    @BeforeEach
    public void setUp() {
        FeatureServiceSubscriber featureService = Mockito.mock(FeatureServiceSubscriber.class);
        Mockito.when(featureService.getCompressionMode()).thenReturn(CompressionMode.OFF);
        compressProcessor = new CompressProcessor(Mockito.mock(DeviceService.class), featureService);
        decompressProcessor = new DecompressProcessor();
        session = Mockito.mock(Session.class);
    }

    @Test
    public void unchangedEmptyUpgradeHandshakeRespmodReturns204() {
        IcapTransaction transaction = makeRespmodTransaction("https://www.example.test/ws", Unpooled.EMPTY_BUFFER);

        Assertions.assertFalse(transaction.isHeadersChanged());
        Assertions.assertFalse(transaction.isContentChanged());

        decompressProcessor.process(transaction);
        compressProcessor.process(transaction);

        Assertions.assertFalse(transaction.isHeadersChanged(),
                "empty upgrade handshake must not be marked header-modified");
        Assertions.assertFalse(transaction.isContentChanged(),
                "empty upgrade handshake must not be marked content-modified");

        IcapResponse response = writeThroughIcapResponseHandler(transaction);
        Assertions.assertEquals(IcapResponseStatus.NO_CONTENT, response.getStatus());
        Assertions.assertNull(response.getHttpResponse());
    }

    @Test
    public void nonEmptyResponseStillUsesIcap200Replacement() {
        IcapTransaction transaction = makeRespmodTransaction("https://www.example.test/page", Unpooled.copiedBuffer("hello", java.nio.charset.StandardCharsets.ISO_8859_1));

        decompressProcessor.process(transaction);
        compressProcessor.process(transaction);

        Assertions.assertTrue(transaction.isHeadersChanged() || transaction.isContentChanged());
        IcapResponse response = writeThroughIcapResponseHandler(transaction);
        try {
            Assertions.assertEquals(IcapResponseStatus.OK, response.getStatus());
            Assertions.assertNotNull(response.getHttpResponse());
            Assertions.assertEquals("hello", response.getHttpResponse().content().toString(java.nio.charset.StandardCharsets.ISO_8859_1));
        } finally {
            response.release();
        }
    }

    private IcapTransaction makeRespmodTransaction(String url, io.netty.buffer.ByteBuf body) {
        IcapRequest icapRequest = new DefaultIcapRequest(IcapVersion.ICAP_1_0, IcapMethod.RESPMOD, "icap://127.0.0.1:1344/response", "127.0.0.1:1344");
        icapRequest.addHeader(IcapHeaders.Names.ALLOW, "204");

        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.CONNECT, url);
        httpRequest.headers().set(HttpHeaders.Names.HOST, "www.example.test");

        FullHttpResponse httpResponse = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK, body);
        httpResponse.headers().set("Sec-Websocket-Protocol", "chat");
        httpResponse.headers().set("X-Upstream-Handshake", "accepted");
        if (body.readableBytes() == 0) {
            httpResponse.headers().set(HttpHeaders.Names.CONTENT_LENGTH, 0);
        } else {
            httpResponse.headers().set(HttpHeaders.Names.CONTENT_TYPE, "text/plain");
            httpResponse.headers().set(HttpHeaders.Names.CONTENT_LENGTH, body.readableBytes());
        }

        // Populate the encapsulated request/response directly, as the ICAP
        // decoder does, so the transaction starts unmodified.
        icapRequest.setHttpRequest(httpRequest);
        icapRequest.setHttpResponse(httpResponse);

        IcapTransaction transaction = new IcapTransaction(icapRequest);
        transaction.setSession(session);
        return transaction;
    }

    private IcapResponse writeThroughIcapResponseHandler(Transaction transaction) {
        EmbeddedChannel channel = new EmbeddedChannel(new IcapResponseHandler());
        try {
            channel.writeOutbound(transaction);
            return channel.readOutbound();
        } finally {
            channel.finishAndReleaseAll();
        }
    }
}
