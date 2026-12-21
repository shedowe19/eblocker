/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.icap.ch.mimo.icap;

import ch.mimo.netty.handler.codec.icap.IcapMethod;
import ch.mimo.netty.handler.codec.icap.IcapRequest;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

public class IcapRequestHandlerTest {

    private IcapRequestHandler handler;
    private IcapRequest request;
    private ChannelHandlerContext context;
    private Channel channel;
    private FatalErrorHandler fatalErrorHandler;

    @BeforeEach
    public void setup() {
        fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        handler = new IcapRequestHandler(fatalErrorHandler);
        request = Mockito.mock(IcapRequest.class);
        context = Mockito.mock(ChannelHandlerContext.class);
        channel = Mockito.mock(Channel.class);
        Mockito.when(context.channel()).thenReturn(channel);
        Mockito.when(request.getMethod()).thenReturn(IcapMethod.RESPMOD);
        Mockito.when(request.refCnt()).thenReturn(1);
    }

    @Test
    public void testRuntimeExceptionReleasesRequestAndClosesChannel() {
        Mockito.doThrow(new RuntimeException("dispatch failed")).when(context).fireChannelRead(Mockito.any());

        handler.channelRead(context, request);

        Mockito.verify(request).release();
        Mockito.verify(channel).close();
    }

    @Test
    public void testErrorIsRethrownAndRequestReleased() {
        Mockito.when(request.refCnt()).thenReturn(1);
        AssertionError error = new AssertionError("fatal dispatch failure");
        Mockito.doThrow(error).when(context).fireChannelRead(Mockito.any());

        Assertions.assertThrows(AssertionError.class, () -> handler.channelRead(context, request));

        Mockito.verify(request).release();
        Mockito.verify(channel, Mockito.never()).close();
        Mockito.verify(fatalErrorHandler).onFatalError("IcapRequestHandler channelRead", error);
    }

    @Test
    public void testErrorAfterReleaseDoesNotDoubleRelease() {
        Mockito.when(request.getMethod()).thenReturn(IcapMethod.OPTIONS);
        Mockito.when(request.refCnt()).thenReturn(0);
        Mockito.doThrow(new AssertionError("write failed")).when(channel).writeAndFlush(Mockito.any());

        Assertions.assertThrows(AssertionError.class, () -> handler.channelRead(context, request));

        Mockito.verify(request, Mockito.times(1)).release();
    }

    @Test
    public void testExceptionCaughtClosesChannel() {
        handler.exceptionCaught(context, new RuntimeException("pipeline failure"));

        Mockito.verify(channel).close();
        Mockito.verifyNoInteractions(fatalErrorHandler);
    }

    @Test
    public void testExceptionCaughtEscalatesError() {
        AssertionError error = new AssertionError("fatal pipeline failure");

        handler.exceptionCaught(context, error);

        Mockito.verify(channel).close();
        Mockito.verify(fatalErrorHandler).onFatalError("ICAP request handler", error);
    }
}
